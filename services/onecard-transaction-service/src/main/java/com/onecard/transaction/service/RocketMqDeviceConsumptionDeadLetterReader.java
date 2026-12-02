package com.onecard.transaction.service;

import com.onecard.common.exception.BizException;
import org.apache.rocketmq.client.QueryResult;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.MessageConst;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.remoting.protocol.ResponseCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = {"spring.flyway.enabled", "onecard.transaction.device-consumer.dlq-replay.enabled"},
        havingValue = "true")
public class RocketMqDeviceConsumptionDeadLetterReader implements DeviceConsumptionDeadLetterReader {

    private static final Logger LOGGER = LoggerFactory.getLogger(RocketMqDeviceConsumptionDeadLetterReader.class);
    private static final int MAX_MATCHES = 32;

    private final DefaultMQProducer queryClient;
    private final String deadLetterTopic;
    private final String consumptionTopic;

    public RocketMqDeviceConsumptionDeadLetterReader(DefaultMQProducer queryClient,
            @Value("${onecard.transaction.device-consumer.consumer-group:onecard-transaction-device-consumption}")
            String consumerGroup,
            @Value("${onecard.transaction.device-consumer.topic:onecard-device-consumption}")
            String consumptionTopic) {
        this.queryClient = queryClient;
        this.deadLetterTopic = "%DLQ%" + consumerGroup;
        this.consumptionTopic = consumptionTopic;
    }

    @Override
    public Optional<DeadLetterMessage> find(UUID messageId) {
        long endTime = System.currentTimeMillis();
        try {
            QueryResult result = queryClient.getDefaultMQProducerImpl().getmQClientFactory().getMQAdminImpl()
                    .queryMessage(deadLetterTopic, messageId.toString(), MAX_MATCHES, 0, endTime);
            List<MessageExt> matches = result.getMessageList().stream()
                    .filter(message -> messageId.toString().equals(message.getKeys())).toList();
            if (matches.isEmpty()) return Optional.empty();

            MessageExt source = matches.getFirst();
            String sourceDigest = sha256(source.getBody());
            for (MessageExt match : matches) {
                if (!consumptionTopic.equals(match.getProperty(MessageConst.PROPERTY_RETRY_TOPIC))
                        || !sourceDigest.equals(sha256(match.getBody()))) {
                    throw new BizException("DEVICE_EVENT_CONFLICT", "DLQ messages with this key are inconsistent");
                }
            }
            if (!consumptionTopic.equals(source.getProperty(MessageConst.PROPERTY_RETRY_TOPIC))) {
                throw new BizException("DEVICE_EVENT_CONFLICT", "DLQ message originated from another topic");
            }
            return Optional.of(new DeadLetterMessage(source.getMsgId(), source.getKeys(),
                    source.getProperty(MessageConst.PROPERTY_RETRY_TOPIC), source.getBody()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BizException("TRANSACTION_UNAVAILABLE", "Unable to query the transaction consumer DLQ");
        } catch (MQClientException exception) {
            if (exception.getResponseCode() == ResponseCode.QUERY_NOT_FOUND
                    || exception.getResponseCode() == ResponseCode.TOPIC_NOT_EXIST) {
                return Optional.empty();
            }
            LOGGER.warn("Transaction consumer DLQ query failed messageId={} errorType={}", messageId,
                    exception.getClass().getSimpleName(), exception);
            throw new BizException("TRANSACTION_UNAVAILABLE", "Unable to query the transaction consumer DLQ");
        }
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
