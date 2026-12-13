package ma.agentdesk.core;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class DeliveryDelayListener {
    private final AgentDeskService service;
    public DeliveryDelayListener(AgentDeskService service) { this.service = service; }
    @KafkaListener(topics = "orders.delivery-delayed", groupId = "agentdesk-logistics")
    public void onDelay(String orderId) { service.notifyDelay(orderId.trim()); }
}
