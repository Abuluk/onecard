package com.onecard.transaction.mapper;

import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.VoucherScopeType;
import com.onecard.transaction.vo.VoucherCampaignVO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class VoucherManagementMapperTest {

    @Test
    void comparesVoucherThresholdsByMonetaryValue() {
        assertThat(VoucherManagementMapper.equalAmount(new BigDecimal("20"), new BigDecimal("20.00"))).isTrue();
        assertThat(VoucherManagementMapper.equalAmount(new BigDecimal("20.01"), new BigDecimal("20.00"))).isFalse();
        assertThat(VoucherManagementMapper.equalAmount(null, null)).isTrue();
        assertThat(VoucherManagementMapper.equalAmount(new BigDecimal("0.00"), null)).isFalse();
    }

    @Test
    void retryWithExistingOperationReturnsCampaignWithoutRewritingItsAccountScope() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        VoucherManagementMapper mapper = new VoucherManagementMapper(jdbc);
        UUID operationId = UUID.randomUUID();
        CreateVoucherCampaignDTO changedRetry = new CreateVoucherCampaignDTO(operationId, "指定名单餐券", "储值券",
                new BigDecimal("30.00"), null, 10, "教职工", "食堂", LocalDate.now().plusDays(20), null,
                VoucherScopeType.ACCOUNT_IDS, null, List.of(UUID.randomUUID()));
        VoucherCampaignVO existing = new VoucherCampaignVO("VCH-existing", "指定名单餐券", "储值券", "¥30.00",
                "教职工", "食堂", 1, 10, 0, LocalDate.now().plusDays(20).toString(), "ACTIVE",
                "ACCOUNT_IDS", "");
        doReturn(List.of(existing)).when(jdbc).query(contains("FROM voucher_campaign WHERE operation_id = ?"),
                any(RowMapper.class), eq(operationId.toString()));

        assertThat(mapper.create(changedRetry, "admin-a")).isEqualTo(existing);

        verify(jdbc).query(contains("FROM voucher_campaign WHERE operation_id = ?"), any(RowMapper.class),
                eq(operationId.toString()));
        verify(jdbc, never()).update(any(String.class), any(Object[].class));
    }
}
