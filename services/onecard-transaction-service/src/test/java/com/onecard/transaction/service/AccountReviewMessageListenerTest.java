package com.onecard.transaction.service;

import java.util.List;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(OutputCaptureExtension.class)
class AccountReviewMessageListenerTest {
    private final AccountReviewEventHandler handler = mock(AccountReviewEventHandler.class);
    private final AccountReviewMessageListener listener = new AccountReviewMessageListener(handler);

    @Test
    void acknowledgesOnlyAfterTheEventIsProcessed() {
        MessageExt message = new MessageExt();
        message.setBody(new byte[] {1});
        assertThat(listener.consumeMessage(List.of(message), null)).isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(handler).handle(message.getBody());
    }

    @Test
    void retriesFailuresAndUnexpectedBatches(CapturedOutput output) {
        MessageExt message = new MessageExt();
        message.setBody(new byte[] {1});
        assertThat(listener.consumeMessage(List.of(message, message), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        verifyNoInteractions(handler);
        doThrow(new IllegalStateException("sensitive payload sentinel")).when(handler).handle(any());
        assertThat(listener.consumeMessage(List.of(message), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        assertThat(output).contains("java.lang.IllegalStateException", "AccountReviewMessageListenerTest")
                .doesNotContain("sensitive payload sentinel");
    }
}
