package com.onecard.transaction.service;

import com.onecard.common.security.SignedEvent;
import java.security.KeyPairGenerator;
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
    private final java.security.KeyPair keyPair = keyPair();
    private final AccountReviewMessageListener listener = new AccountReviewMessageListener(handler, keyPair.getPublic());

    @Test
    void acknowledgesOnlyAfterTheEventIsProcessed() {
        MessageExt message = signedMessage();
        assertThat(listener.consumeMessage(List.of(message), null)).isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(handler).handle(message.getBody());
    }

    @Test
    void retriesFailuresAndUnexpectedBatches(CapturedOutput output) {
        MessageExt message = signedMessage();
        assertThat(listener.consumeMessage(List.of(message, message), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        verifyNoInteractions(handler);
        doThrow(new IllegalStateException("sensitive payload sentinel")).when(handler).handle(any());
        assertThat(listener.consumeMessage(List.of(message), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        assertThat(output).contains("java.lang.IllegalStateException", "AccountReviewMessageListenerTest")
                .doesNotContain("sensitive payload sentinel");
    }

    @Test
    void rejectsUnsignedOrTamperedMessagesBeforeInvokingHandler() {
        MessageExt unsigned = signedMessage();
        unsigned.putUserProperty(SignedEvent.SIGNATURE_PROPERTY, "invalid");
        MessageExt tampered = signedMessage();
        tampered.setBody(new byte[] {2});
        assertThat(listener.consumeMessage(List.of(unsigned), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        assertThat(listener.consumeMessage(List.of(tampered), null)).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        verifyNoInteractions(handler);
    }

    private MessageExt signedMessage() {
        MessageExt message = new MessageExt();
        message.setTopic("account-events");
        message.setTags("RESERVATION_REVIEW_APPROVED");
        message.setKeys("event-1");
        message.setBody(new byte[] {1});
        message.putUserProperty(SignedEvent.SIGNATURE_PROPERTY, SignedEvent.sign(keyPair.getPrivate(),
                message.getTopic(), message.getTags(), message.getKeys(), message.getBody()));
        return message;
    }

    private static java.security.KeyPair keyPair() {
        try {
            return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
