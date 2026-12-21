package com.onecard.device.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceOutboxMapperTest {

    @Mock
    private JdbcTemplate jdbc;

    private DeviceOutboxMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new DeviceOutboxMapper(jdbc);
    }

    @Test
    void returnsZeroWhenThereAreNoPendingEvents() {
        when(jdbc.queryForObject(anyString(), eq(Timestamp.class))).thenReturn(null);

        assertThat(mapper.oldestPendingAgeSeconds()).isZero();
    }

    @Test
    void calculatesTheAgeOfTheOldestPendingEvent() {
        when(jdbc.queryForObject(anyString(), eq(Timestamp.class)))
                .thenReturn(Timestamp.from(Instant.now().minusSeconds(30)));

        assertThat(mapper.oldestPendingAgeSeconds()).isBetween(29L, 35L);
    }
}
