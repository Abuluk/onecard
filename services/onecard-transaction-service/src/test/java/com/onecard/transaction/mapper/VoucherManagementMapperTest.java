package com.onecard.transaction.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.DecideVoucherApprovalDTO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class VoucherManagementMapperTest {
    @Test
    void persistsCampaignsAndApprovalDecisionsIdempotently() {
        SingleConnectionDataSource source = new SingleConnectionDataSource(
                "jdbc:h2:mem:voucher_management_" + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1",
                "sa", "", true);
        try {
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            VoucherManagementMapper mapper = new VoucherManagementMapper(new JdbcTemplate(source));
            CreateVoucherCampaignDTO request = new CreateVoucherCampaignDTO(UUID.randomUUID(), "迎新餐券", "储值券",
                    new BigDecimal("50.00"), null, 100, "2026级新生", "全校食堂",
                    LocalDate.now().plusDays(30), "学生工作处");

            var created = mapper.create(request, "admin-user");
            assertThat(created.status()).isEqualTo("PENDING");
            assertThat(mapper.matches(created.id(), request)).isTrue();
            assertThat(mapper.approvals(0, 20)).hasSize(1);

            var retried = mapper.create(request, "different-admin");
            assertThat(retried.id()).isEqualTo(created.id());
            assertThat(mapper.approvalCount()).isEqualTo(1);

            String approvalId = mapper.approvals(0, 20).getFirst().id();
            UUID decisionOperationId = UUID.randomUUID();
            mapper.decide(approvalId, new DecideVoucherApprovalDTO(decisionOperationId, true), "reviewer");
            assertThat(mapper.approvalStatus(approvalId)).isEqualTo("APPROVED");
            assertThat(mapper.campaignStatus(created.id())).isEqualTo("ACTIVE");
            assertThat(mapper.approvalIdForDecisionOperation(decisionOperationId)).isEqualTo(approvalId);
            assertThat(mapper.campaignCount("迎新", "ACTIVE")).isEqualTo(1);
        } finally {
            source.destroy();
        }
    }
}
