package com.onecard.transaction.service;

import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyContext;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.common.message.MessageExt;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class DeviceConsumptionMessageListenerTest {

    @Test
    void requestsRedeliveryWhenTheHandlerFails() {
        DeviceConsumptionEventHandler handler = mock(DeviceConsumptionEventHandler.class);
        doThrow(new IllegalStateException("transaction service unavailable"))
                .when(handler).handle(any(byte[].class));
        DeviceConsumptionMessageListener listener = new DeviceConsumptionMessageListener(handler);
        MessageExt message = message();

        ConsumeConcurrentlyStatus result = listener.consumeMessage(List.of(message),
                mock(ConsumeConcurrentlyContext.class));

        assertThat(result).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
        verify(handler).handle(message.getBody());
    }

    @Test
    void defersBatchesSoEachEventReceivesAnIndependentResult() {
        DeviceConsumptionEventHandler handler = mock(DeviceConsumptionEventHandler.class);
        DeviceConsumptionMessageListener listener = new DeviceConsumptionMessageListener(handler);

        ConsumeConcurrentlyStatus result = listener.consumeMessage(List.of(message(), message()),
                mock(ConsumeConcurrentlyContext.class));

        assertThat(result).isEqualTo(ConsumeConcurrentlyStatus.RECONSUME_LATER);
    }

    private static MessageExt message() {
        MessageExt message = new MessageExt();
        message.setKeys("synthetic-message-id");
        message.setBody("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return message;
    }
}
