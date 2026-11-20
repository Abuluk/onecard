package com.onecard.transaction.service;

import com.onecard.transaction.dto.OfflineReviewResultDTO;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AccountReviewEventHandlerTest {
    private final OfflineReviewService review = mock(OfflineReviewService.class);
    private final AccountReviewEventHandler handler = new AccountReviewEventHandler(JsonMapper.builder().build(), review);

    @Test
    void parsesApprovedAccountEventIntoReviewResult() {
        UUID reservation = UUID.randomUUID();
        UUID journal = UUID.randomUUID();
        String body = event("RESERVATION_REVIEW_APPROVED", reservation, "APPROVED", journal.toString());
        handler.handle(body.getBytes(StandardCharsets.UTF_8));
        var capture = org.mockito.ArgumentCaptor.forClass(OfflineReviewResultDTO.class);
        verify(review).applyReviewResult(capture.capture());
        assertThat(capture.getValue().offlineOperationId()).isEqualTo("offline-1");
        assertThat(capture.getValue().amount()).isEqualByComparingTo("2.00");
        assertThat(capture.getValue().journalId()).isEqualTo(journal);
    }

    @Test
    void parsesCompensationJournalWithoutTreatingItAsAnApprovedDebit() {
        UUID journal = UUID.randomUUID();
        handler.handle(event("RESERVATION_REVIEW_COMPENSATED", UUID.randomUUID(), "COMPENSATED", journal.toString())
                .getBytes(StandardCharsets.UTF_8));
        var capture = org.mockito.ArgumentCaptor.forClass(OfflineReviewResultDTO.class);
        verify(review).applyReviewResult(capture.capture());
        assertThat(capture.getValue().decision()).isEqualTo(OfflineReviewResultDTO.Decision.COMPENSATED);
        assertThat(capture.getValue().journalId()).isEqualTo(journal);
    }

    @Test
    void rejectsMismatchedTypeAndDecisionBeforeMutation() {
        String body = event("RESERVATION_REVIEW_APPROVED", UUID.randomUUID(), "COMPENSATING", null);
        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(review);
    }

    @Test
    void propagatesReviewFailureSoBrokerCanRetry() {
        UUID reservation = UUID.randomUUID();
        org.mockito.Mockito.when(review.applyReviewResult(any())).thenThrow(new IllegalStateException("not ready"));
        String body = event("RESERVATION_REVIEW_REJECTED", reservation, "COMPENSATING", null);
        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8))).hasMessageContaining("not ready");
    }

    private static String event(String type, UUID reservation, String decision, String journal) {
        String payload = "{\\\"holdOperationId\\\":\\\"offline-1\\\",\\\"reservationId\\\":\\\""
                + reservation + "\\\",\\\"amount\\\":2.00,\\\"decision\\\":\\\"" + decision
                + "\\\",\\\"journalId\\\":" + (journal == null ? "null" : "\\\"" + journal + "\\\"") + "}";
        return "{\"eventId\":\"event-1\",\"operationId\":\"review-1\",\"eventType\":\"" + type
                + "\",\"schemaVersion\":1,\"aggregateType\":\"RESERVATION\",\"aggregateId\":\""
                + reservation + "\",\"payload\":\"" + payload + "\"}";
    }
}
