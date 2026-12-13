package ma.agentdesk.core;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AgentDeskService {
    private final JdbcTemplate db;
    private final PolicyAnswerGenerator answerGenerator;
    private final VectorStore vectors;
    public AgentDeskService(JdbcTemplate db, PolicyAnswerGenerator answerGenerator, VectorStore vectors) {
        this.db = db; this.answerGenerator = answerGenerator; this.vectors = vectors;
    }

    public Reply handle(String conversationId, String customerId, String message) {
        if (customerId == null || customerId.isBlank()) throw new SecurityException("Identité client authentifiée requise.");
        String q = message.toLowerCase(Locale.ROOT);
        Integer failures = db.queryForObject("SELECT count(*) FROM agentdesk_metrics WHERE conversation_id=? AND outcome IN ('NO_SOURCE','DENIED_OR_UNKNOWN','NEED_ORDER')", Integer.class, conversationId);
        if (failures != null && failures >= 2) return escalate(conversationId, customerId, "Échecs répétés dans la conversation");
        if (q.contains("conseiller") || q.contains("humain") || q.contains("chi wahed") || q.contains("nhedar m3a")) return escalate(conversationId, customerId, "Demande explicite du client");
        if (q.contains("rembours") || q.contains("refund") || q.contains("rje3 flous") || q.contains("bghit flous")) return refund(conversationId, customerId, message);
        if (frustrated(q)) return escalate(conversationId, customerId, "Frustration détectée");
        if (q.contains("commande") || q.contains("suivi") || q.contains("wslat") || q.contains("waslat") || q.contains("order")) {
            String orderId = extractOrderId(message);
            if (orderId != null) return orderStatus(conversationId, customerId, orderId);
            return record(conversationId, "logistics", "ANSWERED", "Précisez le numéro de commande pour consulter son suivi.");
        }
        if (isPolicyQuestion(q)) return policyAnswer(conversationId, message);
        return record(conversationId, "orchestrator", "OUT_OF_SCOPE", "Je peux vous aider pour les politiques, les commandes, les remboursements et les livraisons. Vous pouvez aussi demander un conseiller.");
    }

    private Reply policyAnswer(String id, String question) {
        List<Document> hits = vectors.similaritySearch(SearchRequest.builder().query(question).topK(4).build());
        if (hits == null || hits.isEmpty()) return record(id, "support", "NO_SOURCE", "Je n’ai pas trouvé cette information dans la documentation officielle. Je peux vous mettre en relation avec un conseiller.");
        String context = hits.stream().map(d -> "[source: " + d.getMetadata().getOrDefault("source", "document officiel") + "]\n" + d.getText()).reduce((a,b) -> a + "\n\n" + b).orElse("");
        String citations = hits.stream().map(d -> String.valueOf(d.getMetadata().getOrDefault("source", "document officiel"))).distinct().reduce((a,b) -> a + ", " + b).orElse("document officiel");
        String answer = answerGenerator.generate(question, context, hits.get(0).getText());
        if (!answer.contains("[")) answer += "\n\nSources : " + citations;
        return record(id, "support", "ANSWERED", answer);
    }

    private Reply orderStatus(String id, String customer, String orderId) {
        List<OrderView> rows = db.query("SELECT order_id,customer_id,amount_mad,status FROM customer_orders WHERE order_id=? AND customer_id=?", (rs,n)->new OrderView(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getString(4)), orderId, customer);
        if (rows.isEmpty()) return record(id,"logistics","DENIED_OR_UNKNOWN","Cette commande est introuvable pour votre compte.");
        return record(id,"logistics","ANSWERED","La commande " + orderId + " est au statut : " + rows.get(0).status() + ".");
    }

    private Reply refund(String id, String customer, String message) {
        String orderId = extractOrderId(message);
        if (orderId == null) return record(id,"billing","NEED_ORDER","Indiquez le numéro de commande pour vérifier l’éligibilité au remboursement.");
        List<OrderView> rows = db.query("SELECT order_id,customer_id,amount_mad,status FROM customer_orders WHERE order_id=? AND customer_id=?", (rs,n)->new OrderView(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getString(4)), orderId, customer);
        if (rows.isEmpty()) return record(id,"billing","DENIED_OR_UNKNOWN","Je ne peux pas accéder à cette commande.");
        OrderView order = rows.get(0);
        if (List.of("REFUNDED","CANCELLED").contains(order.status().toUpperCase(Locale.ROOT))) return record(id,"billing","INELIGIBLE","Cette commande n’est pas éligible à un nouveau remboursement.");
        String reason = message.substring(0, Math.min(message.length(),900));
        db.update("INSERT INTO refund_requests(order_id,customer_id,amount_mad,reason,status,idempotency_key) VALUES (?,?,?,?,?,?) ON CONFLICT(order_id) DO NOTHING", orderId,customer,order.amountMad(),reason,order.amountMad()>300?"PENDING_HUMAN_APPROVAL":"STARTED","refund:"+orderId);
        if (order.amountMad()>300) {
            db.update("INSERT INTO human_escalations(conversation_id,customer_id,reason) VALUES (?,?,?) ON CONFLICT(conversation_id) DO NOTHING",id,customer,"Validation remboursement "+orderId+" ("+order.amountMad()+" MAD)");
            return record(id,"billing","PENDING_APPROVAL","La demande de remboursement de " + order.amountMad() + " MAD est en attente de validation humaine.");
        }
        db.update("UPDATE customer_orders SET status='REFUND_IN_PROGRESS',updated_at=now() WHERE order_id=? AND customer_id=?",orderId,customer);
        return record(id,"billing","REFUND_STARTED","La demande de remboursement de " + order.amountMad() + " MAD pour " + orderId + " est lancée.");
    }

    @Transactional public Reply approveRefund(String orderId,String operator) {
        int n=db.update("UPDATE refund_requests SET status='APPROVED',approved_by=?,updated_at=now() WHERE order_id=? AND status='PENDING_HUMAN_APPROVAL'",operator,orderId);
        if(n==0) throw new IllegalArgumentException("Aucun remboursement en attente pour cette commande.");
        db.update("UPDATE customer_orders SET status='REFUND_IN_PROGRESS',updated_at=now() WHERE order_id=?",orderId);
        return new Reply("billing","APPROVED","Remboursement " + orderId + " approuvé par " + operator + ".");
    }
    public Reply escalate(String id,String customer,String reason) {
        db.update("INSERT INTO human_escalations(conversation_id,customer_id,reason) VALUES (?,?,?) ON CONFLICT(conversation_id) DO NOTHING",id,customer,reason);
        return record(id,"orchestrator","ESCALATED","Votre demande a été transmise à un conseiller.");
    }
    public Reply resolveEscalation(String id,String operator,String message) {
        if(db.update("UPDATE human_escalations SET status='RESOLVED',resolved_by=? WHERE conversation_id=? AND status='OPEN'",operator,id)==0) throw new IllegalArgumentException("Aucune escalade ouverte pour cette conversation.");
        return new Reply("human","RESOLVED",message);
    }
    public void ingest(String source,String content) {
        String safe=source.replace("</source>","");
        vectors.add(List.of(new Document("<source>"+safe+"</source>\n"+content, java.util.Map.of("source",safe))));
    }
    public OrderView createOrder(String id,String customer,int amount,String status) {
        if(amount<0) throw new IllegalArgumentException("Le montant doit être positif.");
        db.update("INSERT INTO customer_orders(order_id,customer_id,amount_mad,status) VALUES (?,?,?,?) ON CONFLICT(order_id) DO UPDATE SET customer_id=EXCLUDED.customer_id,amount_mad=EXCLUDED.amount_mad,status=EXCLUDED.status,updated_at=now()",id,customer,amount,status);
        return new OrderView(id,customer,amount,status);
    }
    public Dashboard dashboard() {
        Integer conv=db.queryForObject("SELECT count(DISTINCT conversation_id) FROM agentdesk_metrics WHERE created_at>now()-interval '24 hours'",Integer.class);
        BigDecimal cost=db.queryForObject("SELECT coalesce(sum(estimated_cost_usd),0) FROM agentdesk_metrics WHERE created_at>now()-interval '24 hours'",BigDecimal.class);
        Integer escalations=db.queryForObject("SELECT count(*) FROM human_escalations WHERE created_at>now()-interval '24 hours'",Integer.class);
        Integer pending=db.queryForObject("SELECT count(*) FROM refund_requests WHERE status='PENDING_HUMAN_APPROVAL'",Integer.class);
        return new Dashboard(conv,cost,escalations,pending);
    }
    @Transactional public void notifyDelay(String orderId) {
        List<String> owners = db.query("UPDATE customer_orders SET status='DELIVERY_DELAYED',updated_at=now() WHERE order_id=? RETURNING customer_id", (rs,n)->rs.getString(1), orderId);
        if (!owners.isEmpty()) db.update("INSERT INTO customer_notifications(order_id,customer_id,message) VALUES (?,?,?)", orderId, owners.get(0), "Votre commande " + orderId + " connaît un retard de livraison.");
    }
    private Reply record(String id,String agent,String outcome,String text) {
        db.update("INSERT INTO agentdesk_metrics(conversation_id,agent,outcome,estimated_cost_usd) VALUES (?,?,?,?)",id,agent,outcome,BigDecimal.ZERO);
        return new Reply(agent,outcome,text);
    }
    private static boolean isPolicyQuestion(String q) { return List.of("politique","délai","delai","retour","garantie","livraison","agadir","delivery","return","ch7al","twasal").stream().anyMatch(q::contains); }
    private static boolean frustrated(String q) { return List.of("inadmissible","inacceptable","honte","nul","furieux","énervé","enervé","réclamation","reclamation","m3ssab","3yit","khayb").stream().anyMatch(q::contains); }
    private static String extractOrderId(String q) { var m=java.util.regex.Pattern.compile("\\b([A-Z]{1,4}-\\d{3,})\\b",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(q); return m.find()?m.group(1).toUpperCase(Locale.ROOT):null; }
    public record Reply(String agent,String status,String message) {}
    public record OrderView(String orderId,String customerId,int amountMad,String status) {}
    public record Dashboard(int conversations24h,BigDecimal estimatedCostUsd24h,int escalations24h,int pendingApprovals) {}
}
