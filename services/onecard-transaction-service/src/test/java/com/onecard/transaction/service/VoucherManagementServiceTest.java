package com.onecard.transaction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.onecard.common.exception.BizException;
import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.DecideVoucherApprovalDTO;
import com.onecard.transaction.dto.UpdateVoucherCampaignStatusDTO;
import com.onecard.transaction.mapper.VoucherManagementMapper;
import com.onecard.transaction.vo.VoucherApprovalVO;
import com.onecard.transaction.vo.VoucherApprovalPageVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class VoucherManagementServiceTest {
    private static final String CAMPAIGN_ID = "VCH-12345678";
    private static final String APPROVAL_ID = "AP-12345678";

    @Mock
    private VoucherManagementMapper vouchers;

    @InjectMocks
    private VoucherManagementService service;

    @Test
    void createsDraftCampaignWhenApprovalDepartmentIsEmpty() {
        CreateVoucherCampaignDTO request = campaign(null);
        VoucherCampaignVO expected = campaignVO("DRAFT");
        when(vouchers.create(request, "admin-subject")).thenReturn(expected);
        when(vouchers.matches(CAMPAIGN_ID, request)).thenReturn(true);

        assertThat(service.create(request, "admin-subject")).isEqualTo(expected);
    }

    @Test
    void rejectsMissingDiscountThreshold() {
        CreateVoucherCampaignDTO request = new CreateVoucherCampaignDTO(UUID.randomUUID(), "迎新补贴", "满减券",
                new BigDecimal("8.00"), null, 100, "新生", "食堂", LocalDate.now().plusDays(7), null);

        assertThatThrownBy(() -> service.create(request, "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("Threshold is required");
        verifyNoInteractions(vouchers);
    }

    @Test
    void rejectsFractionalCountVoucherValue() {
        CreateVoucherCampaignDTO request = new CreateVoucherCampaignDTO(UUID.randomUUID(), "乘车次卡", "次卡券",
                new BigDecimal("2.50"), null, 100, "教职工", "校车", LocalDate.now().plusDays(7), null);

        assertThatThrownBy(() -> service.create(request, "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("positive whole number");
        verifyNoInteractions(vouchers);
    }

    @Test
    void rejectsExpiredCampaign() {
        CreateVoucherCampaignDTO request = new CreateVoucherCampaignDTO(UUID.randomUUID(), "迎新补贴", "储值券",
                new BigDecimal("8.00"), null, 100, "新生", "食堂", LocalDate.now().minusDays(1), null);

        assertThatThrownBy(() -> service.create(request, "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("must not be in the past");
        verifyNoInteractions(vouchers);
    }

    @Test
    void changesCampaignStatusToRequestedValue() {
        when(vouchers.campaignStatus(CAMPAIGN_ID)).thenReturn("ACTIVE");
        when(vouchers.campaign(CAMPAIGN_ID)).thenReturn(campaignVO("PAUSED"));

        assertThat(service.changeStatus(CAMPAIGN_ID, new UpdateVoucherCampaignStatusDTO("PAUSED"), "admin-subject"))
                .isEqualTo(campaignVO("PAUSED"));
        verify(vouchers).updateCampaignStatus(CAMPAIGN_ID, "PAUSED", "admin-subject");
    }

    @Test
    void rejectsActivatingExpiredCampaign() {
        when(vouchers.campaignStatus(CAMPAIGN_ID)).thenReturn("PAUSED");
        when(vouchers.campaignExpiresOn(CAMPAIGN_ID)).thenReturn(LocalDate.now().minusDays(1));

        assertThatThrownBy(() -> service.changeStatus(CAMPAIGN_ID,
                new UpdateVoucherCampaignStatusDTO("ACTIVE"), "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("cannot be activated");
    }

    @Test
    void rejectsStatusChangeWhileCampaignIsPendingApproval() {
        when(vouchers.campaignStatus(CAMPAIGN_ID)).thenReturn("PENDING");

        assertThatThrownBy(() -> service.changeStatus(CAMPAIGN_ID,
                new UpdateVoucherCampaignStatusDTO("ACTIVE"), "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("must be decided through approval");
    }

    @Test
    void approvesPendingCampaignIdempotently() {
        when(vouchers.approvalStatus(APPROVAL_ID)).thenReturn("PENDING", "APPROVED");
        when(vouchers.campaignIdForApproval(APPROVAL_ID)).thenReturn(CAMPAIGN_ID);
        when(vouchers.campaignExpiresOn(CAMPAIGN_ID)).thenReturn(LocalDate.now().plusDays(10));
        DecideVoucherApprovalDTO decision = new DecideVoucherApprovalDTO(UUID.randomUUID(), true);

        service.decide(APPROVAL_ID, decision, "admin-subject");

        verify(vouchers).decide(APPROVAL_ID, decision, "admin-subject");
    }

    @Test
    void rejectsDecisionOperationIdReusedForAnotherApproval() {
        UUID operationId = UUID.randomUUID();
        when(vouchers.approvalStatus(APPROVAL_ID)).thenReturn("PENDING");
        when(vouchers.approvalIdForDecisionOperation(operationId)).thenReturn("AP-OTHER");

        assertThatThrownBy(() -> service.decide(APPROVAL_ID,
                new DecideVoucherApprovalDTO(operationId, true), "admin-subject"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("different approval");
    }

    @Test
    void listsApprovalRequests() {
        List<VoucherApprovalVO> expected = List.of(new VoucherApprovalVO(APPROVAL_ID, "学生处", "admin",
                "迎新补贴", "储值券 · ¥50", 100, "¥ 5000.00", "2026-12-25 10:00", "待审核"));
        when(vouchers.approvals(0, 20)).thenReturn(expected);
        when(vouchers.approvalCount()).thenReturn(1L);

        assertThat(service.approvals(0, 20)).isEqualTo(new VoucherApprovalPageVO(expected, 0, 20, 1));
    }

    private static CreateVoucherCampaignDTO campaign(String department) {
        return new CreateVoucherCampaignDTO(UUID.randomUUID(), "迎新补贴", "储值券", new BigDecimal("50.00"), null,
                100, "2026级新生", "全校食堂", LocalDate.now().plusDays(30), department);
    }

    private static VoucherCampaignVO campaignVO(String status) {
        return new VoucherCampaignVO(CAMPAIGN_ID, "迎新补贴", "储值券", "¥50.00", "2026级新生", "全校食堂",
                0, 100, 0, LocalDate.now().plusDays(30).toString(), status);
    }
}
