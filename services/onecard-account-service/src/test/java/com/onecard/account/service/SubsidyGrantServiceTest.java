package com.onecard.account.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.onecard.account.api.dto.AccountOperationType;
import com.onecard.account.api.dto.AccountOperationVO;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.OperationStatus;
import com.onecard.account.dto.CreateSubsidyBatchDTO;
import com.onecard.account.dto.DecideSubsidyApprovalDTO;
import com.onecard.account.dto.SubsidyScopeType;
import com.onecard.account.mapper.SubsidyMapper;
import com.onecard.account.vo.SubsidyBatchVO;
import com.onecard.account.vo.SubsidyRecipientVO;
import com.onecard.common.exception.BizException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SubsidyGrantServiceTest {
    private static final UUID BATCH_ID = UUID.fromString("27df9c6a-3cc7-4e99-8e55-f37a2b56fa94");
    private static final UUID ACCOUNT_ID = UUID.fromString("d71f79c4-2dd9-44fc-838a-3d76f86d04a1");
    private static final UUID OPERATION_ID = UUID.fromString("0f2ed6f2-1a5e-42a4-bcbb-5be56da052c0");
    private static final String ACTOR = "user:admin-a";

    @Mock
    private SubsidyMapper subsidies;

    @Mock
    private AccountDomainService accounts;

    @InjectMocks
    private SubsidyGrantService service;

    @Test
    void createsBatchFromAnActiveAccountSourceAndSnapshotsRecipients() {
        CreateSubsidyBatchDTO request = new CreateSubsidyBatchDTO(OPERATION_ID, "冬季生活补助", "学生工作处",
                SubsidyScopeType.SUBJECT_SOURCE, "student", List.of(), new BigDecimal("200.00"), "困难学生补助");
        SubsidyBatchVO expected = batch("PENDING_APPROVAL", 0, 0);
        when(subsidies.findByOperationId(OPERATION_ID)).thenReturn(null);
        when(subsidies.activeAccountsBySource("student", 5001)).thenReturn(List.of(ACCOUNT_ID));
        when(subsidies.findById(any(UUID.class))).thenReturn(expected);

        assertThat(service.create(request, ACTOR)).isEqualTo(expected);
        verify(subsidies).create(any(UUID.class), eq(request), eq("student"), eq(ACTOR),
                eq(List.of(ACCOUNT_ID)), eq(new BigDecimal("200.00")));
    }

    @Test
    void refusesToCreateAnEmptyScope() {
        CreateSubsidyBatchDTO request = new CreateSubsidyBatchDTO(OPERATION_ID, "空范围", "学生工作处",
                SubsidyScopeType.SUBJECT_SOURCE, "student", List.of(), new BigDecimal("200.00"), "测试");
        when(subsidies.findByOperationId(OPERATION_ID)).thenReturn(null);
        when(subsidies.activeAccountsBySource("student", 5001)).thenReturn(List.of());

        assertThatThrownBy(() -> service.create(request, ACTOR))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("no active accounts");
        verify(subsidies, never()).create(any(), any(), any(), any(), any(), any());
    }

    @Test
    void requiresTwoDifferentApproversBeforeDisbursement() {
        SubsidyBatchVO pending = batch("PENDING_APPROVAL", 0, 0);
        SubsidyBatchVO approvedOnce = batch("PENDING_APPROVAL", 1, 0);
        SubsidyBatchVO approvedTwice = batch("APPROVED", 2, 0);
        when(subsidies.findByIdForUpdate(BATCH_ID)).thenReturn(pending);
        when(subsidies.findApprovalByOperation(OPERATION_ID)).thenReturn(null);
        when(subsidies.findApprovalBySubject(BATCH_ID, ACTOR)).thenReturn(null);
        when(subsidies.findById(BATCH_ID)).thenReturn(approvedOnce);
        when(subsidies.approvedCount(BATCH_ID)).thenReturn(1);
        service.decide(BATCH_ID, new DecideSubsidyApprovalDTO(OPERATION_ID,
                DecideSubsidyApprovalDTO.Decision.APPROVE, "核验通过"), ACTOR);

        UUID secondOperationId = UUID.randomUUID();
        when(subsidies.findByIdForUpdate(BATCH_ID)).thenReturn(approvedOnce);
        when(subsidies.findApprovalByOperation(secondOperationId)).thenReturn(null);
        when(subsidies.findApprovalBySubject(BATCH_ID, "user:admin-b")).thenReturn(null);
        when(subsidies.approvedCount(BATCH_ID)).thenReturn(2);
        when(subsidies.findById(BATCH_ID)).thenReturn(approvedTwice);

        assertThat(service.decide(BATCH_ID, new DecideSubsidyApprovalDTO(secondOperationId,
                DecideSubsidyApprovalDTO.Decision.APPROVE, "复核通过"), "user:admin-b").status())
                .isEqualTo("APPROVED");
        verify(subsidies).updateStatus(BATCH_ID, "APPROVED");
    }

    @Test
    void disbursesWithAStableAccountOperationAndReturnsTheStoredJournalOnRetry() {
        SubsidyBatchVO approved = batch("APPROVED", 2, 0);
        SubsidyRecipientVO pending = new SubsidyRecipientVO(ACCOUNT_ID, "200.00", "PENDING",
                SubsidyMapper.recipientOperationId(BATCH_ID, ACCOUNT_ID), null, Instant.now());
        UUID journalId = UUID.randomUUID();
        SubsidyRecipientVO issued = new SubsidyRecipientVO(ACCOUNT_ID, "200.00", "ISSUED",
                pending.operationId(), journalId, Instant.now());
        when(subsidies.findByIdForUpdate(BATCH_ID)).thenReturn(approved);
        when(subsidies.recipientForUpdate(BATCH_ID, ACCOUNT_ID)).thenReturn(pending);
        when(accounts.credit(any(), eq(ACTOR))).thenReturn(new AccountOperationVO(pending.operationId(), ACCOUNT_ID,
                AccountOperationType.CREDIT, OperationStatus.POSTED, "200.00", CurrencyCode.CNY, journalId));
        when(subsidies.issuedCount(BATCH_ID)).thenReturn(1);
        when(subsidies.recipient(BATCH_ID, ACCOUNT_ID)).thenReturn(issued);

        assertThat(service.disburse(BATCH_ID, ACCOUNT_ID, ACTOR)).isEqualTo(issued);
        verify(subsidies).markIssued(BATCH_ID, ACCOUNT_ID, journalId);
    }

    @Test
    void doesNotMarkAnUnconfirmedCreditAsIssued() {
        SubsidyBatchVO approved = batch("APPROVED", 2, 0);
        SubsidyRecipientVO pending = new SubsidyRecipientVO(ACCOUNT_ID, "200.00", "PENDING",
                SubsidyMapper.recipientOperationId(BATCH_ID, ACCOUNT_ID), null, Instant.now());
        when(subsidies.findByIdForUpdate(BATCH_ID)).thenReturn(approved);
        when(subsidies.recipientForUpdate(BATCH_ID, ACCOUNT_ID)).thenReturn(pending);
        when(accounts.credit(any(), eq(ACTOR))).thenReturn(new AccountOperationVO(pending.operationId(), ACCOUNT_ID,
                AccountOperationType.CREDIT, OperationStatus.NEED_REVIEW, "200.00", CurrencyCode.CNY, null));

        assertThatThrownBy(() -> service.disburse(BATCH_ID, ACCOUNT_ID, ACTOR))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("no confirmed account journal");
        verify(subsidies, never()).markIssued(eq(BATCH_ID), eq(ACCOUNT_ID), any());
    }

    private static SubsidyBatchVO batch(String status, int approvedCount, int issuedCount) {
        return new SubsidyBatchVO(BATCH_ID, "冬季生活补助", "学生工作处", SubsidyScopeType.SUBJECT_SOURCE,
                "student", "200.00", 1, "200.00", approvedCount, issuedCount, status, ACTOR,
                Instant.now(), Instant.now());
    }
}
