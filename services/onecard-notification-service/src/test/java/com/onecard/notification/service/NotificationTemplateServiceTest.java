package com.onecard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.onecard.notification.api.dto.NotificationChannel;
import com.onecard.notification.dto.NotificationTemplateDTO;
import com.onecard.notification.mapper.NotificationTemplateMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

class NotificationTemplateServiceTest {
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:notification_template_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
    private NotificationTemplateService service;

    @BeforeEach
    void setUp() {
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        service = new NotificationTemplateService(new NotificationTemplateMapper(new JdbcTemplate(dataSource),
                JsonMapper.builder().build()), JsonMapper.builder().build(),
                Clock.fixed(Instant.parse("2026-12-15T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void publishesAndRendersOnlyDeclaredScalarVariables() {
        NotificationTemplateDTO draft = new NotificationTemplateDTO("consumption.receipt", 1,
                NotificationChannel.SMS, "zh-CN", "状态：{{status}}", Set.of("status"), "operator-1");

        assertThat(service.create(draft).status()).isEqualTo("DRAFT");
        assertThat(service.publish("consumption.receipt", 1, NotificationChannel.SMS, "zh-CN", "operator-1")
                .status()).isEqualTo("PUBLISHED");

        assertThat(service.render("consumption.receipt", NotificationChannel.SMS, "zh-CN",
                JsonMapper.builder().build().createObjectNode().put("status", "COMPLETED")))
                .isEqualTo("状态：COMPLETED");
    }

    @Test
    void rejectsUndeclaredAndSensitiveVariables() {
        assertThatThrownBy(() -> service.create(new NotificationTemplateDTO("bad", 1, NotificationChannel.SMS,
                "zh-CN", "{{status}}", Set.of("reasonCode"), "operator-1")))
                .hasMessageContaining("undeclared");
        assertThatThrownBy(() -> service.create(new NotificationTemplateDTO("bad-sensitive", 1,
                NotificationChannel.SMS, "zh-CN", "{{phone}}", Set.of("phone"), "operator-1")))
                .hasMessageContaining("undeclared");
    }
}
