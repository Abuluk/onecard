package com.onecard.transaction.service;

import com.onecard.transaction.mapper.OfflineTransactionMapper;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfflineRecoveryServiceTest {
    @Test
    void processesOnlyAClaimedOperationAndReschedulesIt() {
        var mapper = mock(OfflineTransactionMapper.class);
        var review = mock(OfflineReviewService.class);
        when(mapper.nextRecovery(any())).thenReturn("offline-1");
        when(mapper.claimRecovery(eq("offline-1"), any(), any())).thenReturn(true, false);
        var service = new OfflineRecoveryService(mapper, review);
        service.recoverNext();
        service.recoverNext();
        verify(review).advance("offline-1");
        var lease = ArgumentCaptor.forClass(Instant.class);
        var retry = ArgumentCaptor.forClass(Instant.class);
        verify(mapper).completeRecovery(eq("offline-1"), lease.capture(), retry.capture());
        assertThat(retry.getValue()).isBefore(lease.getValue());
    }

    @Test
    void emptyQueueDoesNotContactReviewService() {
        var mapper = mock(OfflineTransactionMapper.class);
        var review = mock(OfflineReviewService.class);
        new OfflineRecoveryService(mapper, review).recoverNext();
        verify(review, never()).advance(any());
    }
}
