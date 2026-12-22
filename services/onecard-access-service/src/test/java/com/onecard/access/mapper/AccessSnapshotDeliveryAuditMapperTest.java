package com.onecard.access.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccessSnapshotDeliveryAuditMapperTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private Connection connection;

    @Mock
    private DatabaseMetaData metadata;

    private AccessSnapshotDeliveryAuditMapper mapper;

    @BeforeEach
    void setUp() throws Exception {
        mapper = new AccessSnapshotDeliveryAuditMapper(jdbc);
        when(connection.getMetaData()).thenReturn(metadata);
        when(jdbc.execute(ArgumentMatchers.<ConnectionCallback<Boolean>>any())).thenAnswer(invocation -> {
            ConnectionCallback<Boolean> callback = invocation.getArgument(0);
            return callback.doInConnection(connection);
        });
    }

    @Test
    void usesMergeHandlingForOpenGauss() throws Exception {
        when(metadata.getDatabaseProductName()).thenReturn("openGauss");

        mapper.lockHead("tenant-a", "door-a", Instant.now());

        assertMergeStatementContains("MERGE INTO access_snapshot_delivery_audit_head");
    }

    @Test
    void preservesMysqlConflictHandlingForExistingDeployments() throws Exception {
        when(metadata.getDatabaseProductName()).thenReturn("MySQL");

        mapper.lockHead("tenant-a", "door-a", Instant.now());

        assertInsertStatementContains("ON DUPLICATE KEY UPDATE");
    }

    private void assertInsertStatementContains(String statement) {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq("tenant-a"), eq("door-a"), any(), any());
        assertThat(sql.getValue()).contains(statement);
    }

    private void assertMergeStatementContains(String statement) {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq("tenant-a"), eq("door-a"), any());
        assertThat(sql.getValue()).contains(statement);
    }
}
