package com.onecard.transaction.service;

import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.remoting.protocol.ResponseCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;

class RocketMqDeviceConsumptionDeadLetterReaderTest {

    @ParameterizedTest
    @ValueSource(ints = {ResponseCode.QUERY_NOT_FOUND, ResponseCode.TOPIC_NOT_EXIST})
    void returnsEmptyWhileMessageHasNotReachedDlqYet(int responseCode) throws Exception {
        UUID messageId = UUID.randomUUID();
        String consumerGroup = "device-consumer-test";
        DefaultMQProducer queryClient = mock(DefaultMQProducer.class, RETURNS_DEEP_STUBS);
        when(queryClient.getDefaultMQProducerImpl().getmQClientFactory().getMQAdminImpl()
                .queryMessage(eq("%DLQ%" + consumerGroup), eq(messageId.toString()), anyInt(), anyLong(), anyLong()))
                .thenThrow(new MQClientException(responseCode, "no matching DLQ message or route"));

        var result = new RocketMqDeviceConsumptionDeadLetterReader(queryClient, consumerGroup,
                "onecard-device-consumption").find(messageId);

        assertThat(result).isEmpty();
    }
}
