package ma.agentdesk.core;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class AgentDeskServiceTest {
    private JdbcTemplate db;
    private AgentDeskService service;

    @BeforeEach
    void setUp() {
        db = mock(JdbcTemplate.class);
        service = new AgentDeskService(db, mock(PolicyAnswerGenerator.class), mock(VectorStore.class));
        when(db.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
    }

    @Test
    void rejectsMessageWithoutAuthenticatedCustomer() {
        assertThrows(SecurityException.class, () -> service.handle("conv-1", null, "Où est ma commande C-1042 ?"));
        verifyNoInteractions(db);
    }

    @Test
    void orderLookupIsRestrictedToTheCurrentCustomer() {
        doReturn(List.of()).when(db).query(anyString(), any(RowMapper.class), any(), any());

        AgentDeskService.Reply reply = service.handle("conv-1", "client-1", "Où est ma commande C-2077 ?");

        assertEquals("DENIED_OR_UNKNOWN", reply.status());
        verify(db).query(contains("order_id=? AND customer_id=?"), any(RowMapper.class), eq("C-2077"), eq("client-1"));
    }

    @Test
    void refundAboveThreeHundredMadWaitsForHumanApproval() {
        doReturn(List.of(new AgentDeskService.OrderView("C-2077", "client-2", 1200, "LIVREE")))
                .when(db).query(anyString(), any(RowMapper.class), any(), any());

        AgentDeskService.Reply reply = service.handle("conv-2", "client-2", "Je demande le remboursement de C-2077");

        assertEquals("PENDING_APPROVAL", reply.status());
        verify(db).update(contains("INSERT INTO refund_requests"), eq("C-2077"), eq("client-2"), eq(1200),
                anyString(), eq("PENDING_HUMAN_APPROVAL"), eq("refund:C-2077"));
        verify(db, never()).update(contains("UPDATE customer_orders SET status='REFUND_IN_PROGRESS'"), any(Object[].class));
    }

    @Test
    void refundAtOrBelowThreeHundredMadStartsAutomatically() {
        doReturn(List.of(new AgentDeskService.OrderView("C-1042", "client-1", 180, "LIVREE")))
                .when(db).query(anyString(), any(RowMapper.class), any(), any());

        AgentDeskService.Reply reply = service.handle("conv-3", "client-1", "Je veux être remboursé pour C-1042");

        assertEquals("REFUND_STARTED", reply.status());
        verify(db).update(contains("REFUND_IN_PROGRESS"), any(Object[].class));
    }
}
