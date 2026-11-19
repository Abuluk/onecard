package com.onecard.transaction.config;

import com.onecard.transaction.service.AccountReviewEventHandler;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AccountReviewConsumerConfigurationTest {
    @Test
    void startsAtTheFirstAvailableMessageAndRetainsFailedEventsForRetry() throws Exception {
        var consumer = new AccountReviewConsumerConfiguration().accountReviewConsumer(
                mock(AccountReviewEventHandler.class), "localhost:9876", "test-review-group", "test-account-events");
        assertThat(consumer.getConsumeFromWhere()).isEqualTo(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        assertThat(consumer.getConsumeMessageBatchMaxSize()).isEqualTo(1);
        assertThat(consumer.getMaxReconsumeTimes()).isEqualTo(Integer.MAX_VALUE);
        assertThat(consumer.getDefaultMQPushConsumerImpl().getSubscriptionInner().get("test-account-events").getSubString())
                .isEqualTo("RESERVATION_REVIEW_APPROVED || RESERVATION_REVIEW_REJECTED");
    }
}
