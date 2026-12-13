package ma.agentdesk.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import ma.agentdesk.core.AgentDeskService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;

@RestController
@RequestMapping("/api/v1")
public class AgentDeskController {
    private final AgentDeskService service;
    public AgentDeskController(AgentDeskService service) { this.service = service; }

    @PostMapping("/conversations/{conversationId}/messages")
    public AgentDeskService.Reply message(@PathVariable String conversationId, @Valid @RequestBody MessageRequest request,
                                           @RequestHeader(name="X-Customer-Id", required=false) String demoCustomerId,
                                           @AuthenticationPrincipal Jwt jwt) {
        String customerId = jwt == null ? demoCustomerId : jwt.getSubject();
        return service.handle(conversationId, customerId, request.message());
    }

    @PostMapping("/knowledge/ingest")
    public IngestReply ingest(@Valid @RequestBody IngestRequest request, @AuthenticationPrincipal Jwt jwt) {
        requireOperator(jwt);
        service.ingest(request.source(), request.content()); return new IngestReply("indexed", request.source());
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public AgentDeskService.OrderView createOrder(@Valid @RequestBody CreateOrder request, @AuthenticationPrincipal Jwt jwt) {
        requireOperator(jwt);
        return service.createOrder(request.orderId(), request.customerId(), request.amountMad(), request.status());
    }

    @PostMapping("/refunds/{orderId}/approve")
    public AgentDeskService.Reply approveRefund(@PathVariable String orderId, @RequestHeader(name="X-Operator-Id", required=false) String demoOperatorId,
                                                  @AuthenticationPrincipal Jwt jwt) {
        String operatorId = operatorIdentity(jwt, demoOperatorId);
        return service.approveRefund(orderId, operatorId);
    }

    @PostMapping("/escalations/{conversationId}/resolve")
    public AgentDeskService.Reply resolve(@PathVariable String conversationId, @RequestHeader(name="X-Operator-Id", required=false) String demoOperatorId,
                                          @RequestBody ResolveRequest request, @AuthenticationPrincipal Jwt jwt) {
        String operatorId = operatorIdentity(jwt, demoOperatorId);
        return service.resolveEscalation(conversationId, operatorId, request.message());
    }

    private String operatorIdentity(Jwt jwt, String demoOperatorId) {
        if (jwt == null) {
            if (demoOperatorId == null || demoOperatorId.isBlank()) throw new SecurityException("Identité opérateur requise.");
            return demoOperatorId;
        }
        requireOperator(jwt);
        return jwt.getSubject();
    }

    private void requireOperator(Jwt jwt) {
        if (jwt == null) return;
        Object access = jwt.getClaim("realm_access");
        if (!(access instanceof java.util.Map<?, ?> map) || !(map.get("roles") instanceof java.util.Collection<?> roles) || !roles.contains("operator"))
            throw new SecurityException("Le rôle operator est requis.");
    }

    @GetMapping("/dashboard") public AgentDeskService.Dashboard dashboard(@AuthenticationPrincipal Jwt jwt) { requireOperator(jwt); return service.dashboard(); }
    @GetMapping("/health/ready") public String ready() { return "ready"; }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ErrorReply badRequest(IllegalArgumentException ex) { return new ErrorReply(ex.getMessage()); }
    @ExceptionHandler(SecurityException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public ErrorReply forbidden(SecurityException ex) { return new ErrorReply(ex.getMessage()); }

    public record MessageRequest(@NotBlank String message) {}
    public record IngestRequest(@NotBlank String source, @NotBlank String content) {}
    public record IngestReply(String status, String source) {}
    public record CreateOrder(@NotBlank String orderId, @NotBlank String customerId, int amountMad, @NotBlank String status) {}
    public record ResolveRequest(@NotBlank String message) {}
    public record ErrorReply(String error) {}
}
