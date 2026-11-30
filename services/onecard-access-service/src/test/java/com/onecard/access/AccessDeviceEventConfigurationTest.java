package com.onecard.access;

import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AccessDeviceEventConfigurationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    @Test
    void migratesTheInboxWhileDeviceConsumersRemainDisabledByDefault() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables "
                + "WHERE table_name = 'DEVICE_EVENT_INBOX'", Integer.class)).isEqualTo(1);
        assertThat(applicationContext.getBeansOfType(DefaultMQPushConsumer.class)).isEmpty();
    }
}
