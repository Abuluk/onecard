package com.onecard.notification.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.onecard.notification.service.NotificationDeliveryProcessor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationWorkerConfigurationTest {
    @Test
    void schedulesOneBoundedBatchPerWorkerTick() {
        NotificationDeliveryProcessor processor = mock(NotificationDeliveryProcessor.class);
        List<Runnable> queued = new ArrayList<>();
        NotificationWorkerConfiguration.NotificationDeliveryScheduler scheduler =
                new NotificationWorkerConfiguration.NotificationDeliveryScheduler(processor, queued::add, 3);

        scheduler.schedule();
        queued.forEach(Runnable::run);

        assertThat(queued).hasSize(3);
        verify(processor, times(3)).processNext();
    }

    @Test
    void capsConfiguredBatchSizeAtOneHundred() {
        List<Runnable> queued = new ArrayList<>();
        NotificationWorkerConfiguration.NotificationDeliveryScheduler scheduler =
                new NotificationWorkerConfiguration.NotificationDeliveryScheduler(
                        mock(NotificationDeliveryProcessor.class), queued::add, 1000);

        scheduler.schedule();

        assertThat(queued).hasSize(100);
    }
}
