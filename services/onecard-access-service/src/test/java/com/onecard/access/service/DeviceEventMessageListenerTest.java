package com.onecard.access.service;

import com.onecard.device.api.dto.DeviceEventType;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeviceEventMessageListenerTest {

    @Test
    void acknowledgesDurablyAcceptedAccessEvent() {
        DeviceEventInboxService inbox = mock(DeviceEventInboxService.class);
        DeviceEventMessageListener listener = new DeviceEventMessageListener(inbox, DeviceEventType.ACCESS);
        MessageExt message = message(new byte[] {1});
        when(inbox.accept(message.getBody(), DeviceEventType.ACCESS))
                .thenReturn(DeviceEventInboxService.Receipt.ACCEPTED);

        ConsumeConcurrentlyStatus result = listener.consumeMessage(List.of(message),
                mock(ConsumeConcurrentlyContext.class));

        assertThat(result).isEqualTo(ConsumeConcurrentlyStatus.CONSUME_SUCCESS);
        verify(inbox).accept(message.getBody(), DeviceEventType.ACCESS);
    }

    @Test
    void retriesWhenEventPersistenceFails() {
        DeviceEventInboxService inbox = mock(DeviceEventInboxService.class);
        DeviceEventMessageListener listener = new DeviceEventMessageListener(inbox, DeviceEventType.VERIFICATION);
        MessageExt message = message(new byte[] {2});
        when(inbox.accept(message.getBody(), DeviceEventType.VERIFICATION))
                .thenThrow(new IllegalStateException("database unavailable"));

        ConsumeConcurrentlyStatus result = listener.consumeMessage(List.of(message),
                mock(ConsumeConcurrentlyContext.class));

        assertThat(result).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
    }

    @Test
    void retriesBatchesSoEachEventHasAnIndependentDurableResult() {
        DeviceEventMessageListener listener = new DeviceEventMessageListener(
                mock(DeviceEventInboxService.class), DeviceEventType.ACCESS);

        ConsumeConcurrentlyStatus result = listener.consumeMessage(List.of(message(new byte[] {1}),
                message(new byte[] {2})), mock(ConsumeConcurrentlyContext.class));

        assertThat(result).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
    }

    private static MessageExt message(byte[] body) {
        MessageExt message = new MessageExt();
        message.setBody(body);
        message.setKeys("message-id");
        return message;
    }
}
