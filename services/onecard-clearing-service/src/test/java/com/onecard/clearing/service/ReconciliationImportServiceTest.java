package com.onecard.clearing.service;

import com.onecard.clearing.api.dto.ReconciliationImportDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class ReconciliationImportServiceTest {
    @Autowired private ReconciliationImportService service;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void registersIdenticalBatchIdempotentlyAndRejectsIdentityConflict() {
        ReconciliationImportDTO request = new ReconciliationImportDTO("ALIPAY_DEV", "batch-1",
                "vault://dev/alipay/batch-1", "a".repeat(64), 12);

        var first = service.register(request);
        var retry = service.register(request);

        assertThat(retry.importId()).isEqualTo(first.importId());
        assertThat(first.status()).isEqualTo("REGISTERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_import", Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> service.register(new ReconciliationImportDTO("ALIPAY_DEV", "batch-1",
                "vault://dev/alipay/changed", "b".repeat(64), 12)))
                .isInstanceOf(com.onecard.common.exception.BizException.class);
    }
}
