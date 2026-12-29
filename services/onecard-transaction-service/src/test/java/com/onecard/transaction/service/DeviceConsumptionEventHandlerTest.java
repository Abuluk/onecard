package com.onecard.transaction.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.DebitCommandStatus;
import com.onecard.account.api.dto.DebitCommandVO;
import com.onecard.account.api.dto.DebitFundsDTO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.common.exception.BizException;
import com.onecard.common.result.Result;
import com.onecard.device.api.DeviceConsumptionDigest;
import com.onecard.risk.api.dto.RiskDecision;
import com.onecard.risk.api.dto.RiskDecisionVO;
import com.onecard.transaction.mapper.DeviceConsumptionInboxMapper;
import com.onecard.transaction.mapper.OfflineTransactionMapper;
import com.onecard.transaction.dto.OfflineAcceptedDTO;
import com.onecard.transaction.mapper.TransactionDebitMapper;
import com.onecard.transaction.api.dto.TransactionDeviceConsumptionDTO;
import com.onecard.transaction.entity.ConsumptionDiscountQuote;
import com.onecard.transaction.vo.VoucherRedemptionVO;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceConsumptionEventHandlerTest {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @Mock
    private DeviceConsumptionInboxMapper inboxMapper;

    @Mock
    private TransactionDebitService transactionService;

    @Mock
    private OfflineReviewService offlineReviewService;

    @Mock
    private VoucherRedemptionService voucherRedemptions;

    private DeviceConsumptionEventHandler handler;

    @BeforeEach
    void setUp() {
        handler = new DeviceConsumptionEventHandler(JSON_MAPPER, inboxMapper, transactionService, offlineReviewService,
                voucherRedemptions);
    }

    @Test
    void validatesAndSubmitsConsumptionWithDeterministicOperationIdentity() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\"}";
        String body = event(payload);
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<com.onecard.account.api.dto.DebitFundsDTO> request = ArgumentCaptor.forClass(
                com.onecard.account.api.dto.DebitFundsDTO.class);
        verify(transactionService).submit(request.capture());
        org.assertj.core.api.Assertions.assertThat(request.getValue().operationId())
                .isEqualTo("school-a:terminal-a:33333333-3333-3333-3333-333333333333");
        org.assertj.core.api.Assertions.assertThat(request.getValue().sourceType()).isEqualTo("DEVICE_CONSUMPTION");
        verify(inboxMapper).processed(eq("33333333-3333-3333-3333-333333333333"), any());
    }

    @Test
    void appliesDiscountBeforeVoucherAndDebitsOnlyTheRemainingAmount() {
        var discounts = org.mockito.Mockito.mock(ConsumptionDiscountService.class);
        var discountedHandler = new DeviceConsumptionEventHandler(JSON_MAPPER, inboxMapper, transactionService,
                offlineReviewService, voucherRedemptions, discounts);
        String operation = "school-a:terminal-a:33333333-3333-3333-3333-333333333333";
        UUID accountId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID claimId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        String body = event("""
                {"accountId":"11111111-1111-1111-1111-111111111111",
                 "cardId":"22222222-2222-2222-2222-222222222222","amount":"10.00","currency":"CNY",
                 "voucherClaimId":"55555555-5555-5555-5555-555555555555","purchaseAmount":"10.00"}
                """);
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), eq(operation), eq("ONLINE"), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        when(discounts.quote(eq(operation), eq(accountId), any(), eq(new BigDecimal("10.00")), eq(false)))
                .thenReturn(new ConsumptionDiscountQuote(operation, new BigDecimal("10.00"), new BigDecimal("8.00"), UUID.randomUUID()));
        var redemption = org.mockito.Mockito.mock(VoucherRedemptionVO.class);
        when(redemption.accountAmount()).thenReturn("3.00");
        when(voucherRedemptions.reserve(eq(operation), eq(claimId), eq(accountId), eq("school-a"), eq("terminal-a"),
                any(), eq(new BigDecimal("8.00")))).thenReturn(redemption);

        discountedHandler.handle(body.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<DebitFundsDTO> debit = ArgumentCaptor.forClass(DebitFundsDTO.class);
        verify(transactionService).submit(debit.capture());
        assertThat(debit.getValue().amount()).isEqualTo("3.00");
    }

    @Test
    void synchronousOnlineDebitDoesNotDependOnItsOfflineReservation() throws Exception {
        UUID messageId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String operationId = "school-a:terminal-a:" + messageId;
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\",\"mode\":\"ONLINE\","
                + "\"reservationId\":\"44444444-4444-4444-8444-444444444444\",\"tokenVersion\":3}";
        JsonNode payloadNode = JSON_MAPPER.readTree(payload);
        String digest = DeviceConsumptionDigest.calculate(payloadNode, JSON_MAPPER);
        TransactionDeviceConsumptionDTO request = new TransactionDeviceConsumptionDTO("school-a", "terminal-a",
                messageId, 1, 7, digest, java.time.Instant.parse("2026-12-08T00:00:00Z"),
                java.time.Instant.parse("2026-12-08T00:00:00Z"), payloadNode);
        var debit = new com.onecard.transaction.entity.TransactionDebit(operationId,
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"), new java.math.BigDecimal("10.00"),
                com.onecard.account.api.dto.CurrencyCode.CNY, "DEVICE_CONSUMPTION", "receipt-1",
                request.occurredAt(), com.onecard.transaction.entity.TransactionDebit.State.RISK_PENDING, null, null,
                com.onecard.transaction.entity.TransactionDebit.AccountProtocol.COMMAND, null);
        when(inboxMapper.claim(eq(messageId.toString()), eq("school-a"), eq("terminal-a"), eq(7L),
                eq(digest), eq(operationId), eq("ONLINE"), any())).thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        when(transactionService.get(operationId)).thenReturn(debit);

        assertThat(handler.submitOnline(request)).isEqualTo(debit);

        ArgumentCaptor<DebitFundsDTO> debitRequest = ArgumentCaptor.forClass(DebitFundsDTO.class);
        verify(transactionService).submit(debitRequest.capture());
        assertThat(debitRequest.getValue().reservationId())
                .isEqualTo(UUID.fromString("44444444-4444-4444-8444-444444444444"));
        assertThat(debitRequest.getValue().deviceId()).isEqualTo("terminal-a");
        assertThat(debitRequest.getValue().tokenVersion()).isEqualTo(3L);
    }

    @Test
    void synchronousOnlineDebitWithoutOfflineAuthorizationSubmitsToTheAccountService() throws Exception {
        UUID messageId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String operationId = "school-a:terminal-a:" + messageId;
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\",\"mode\":\"ONLINE\"}";
        JsonNode payloadNode = JSON_MAPPER.readTree(payload);
        String digest = DeviceConsumptionDigest.calculate(payloadNode, JSON_MAPPER);
        TransactionDeviceConsumptionDTO request = new TransactionDeviceConsumptionDTO("school-a", "terminal-a",
                messageId, 1, 7, digest, java.time.Instant.parse("2026-12-08T00:00:00Z"),
                java.time.Instant.parse("2026-12-08T00:00:00Z"), payloadNode);
        var debit = new com.onecard.transaction.entity.TransactionDebit(operationId,
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                UUID.fromString("22222222-2222-2222-2222-222222222222"), new java.math.BigDecimal("10.00"),
                com.onecard.account.api.dto.CurrencyCode.CNY, "DEVICE_CONSUMPTION", "receipt-1",
                request.occurredAt(), com.onecard.transaction.entity.TransactionDebit.State.RISK_PENDING, null, null,
                com.onecard.transaction.entity.TransactionDebit.AccountProtocol.COMMAND, null);
        when(inboxMapper.claim(eq(messageId.toString()), eq("school-a"), eq("terminal-a"), eq(7L),
                eq(digest), eq(operationId), eq("ONLINE"), any())).thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        when(transactionService.get(operationId)).thenReturn(debit);

        assertThat(handler.submitOnline(request).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.RISK_PENDING);

        verify(transactionService).submit(any(DebitFundsDTO.class));
        verify(inboxMapper).processed(eq(messageId.toString()), any());
    }

    @Test
    void voucherPayloadRequiresBaseAmountToMatchPurchaseAmount() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"8.00\","
                + "\"purchaseAmount\":\"10.00\",\"voucherClaimId\":\"44444444-4444-4444-8444-444444444444\","
                + "\"currency\":\"CNY\",\"mode\":\"ONLINE\"}";

        assertThatThrownBy(() -> handler.validate(event(payload).getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("must match the purchase amount");
    }

    @Test
    void releasesVoucherReservationWhenNoDebitWasPersisted() {
        String operationId = "school-a:terminal-a:33333333-3333-3333-3333-333333333333";
        String claimId = "44444444-4444-4444-8444-444444444444";
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"purchaseAmount\":\"10.00\",\"voucherClaimId\":\"" + claimId + "\","
                + "\"currency\":\"CNY\",\"mode\":\"ONLINE\"}";
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        when(voucherRedemptions.reserve(eq(operationId), eq(UUID.fromString(claimId)), any(), any(), any(), any(), any()))
                .thenReturn(new VoucherRedemptionVO(UUID.randomUUID(), operationId, UUID.fromString(claimId),
                        "VCH-1", "餐券", UUID.randomUUID(), "school-a", "terminal-a", "10.00", "2.00",
                        "8.00", "CNY", "PROCESSING", null));
        when(transactionService.find(operationId)).thenReturn(null);
        org.mockito.Mockito.doThrow(new IllegalStateException("debit registration failed"))
                .when(transactionService).submit(any(DebitFundsDTO.class));

        assertThatThrownBy(() -> handler.handle(event(payload).getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("debit registration failed");

        verify(voucherRedemptions).release(operationId);
        verify(inboxMapper).failed(eq("33333333-3333-3333-3333-333333333333"), any(), any());
    }

    @Test
    void acceptsTheSamePayloadWhenJsonFieldOrderChanges() {
        String payload = "{\"cardId\":\"22222222-2222-2222-2222-222222222222\","
                + "\"amount\":\"10.00\",\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"sourceRef\":\"receipt-1\",\"currency\":\"CNY\"}";
        String body = event(payload, sha256(canonicalPayload(
                "accountId", "11111111-1111-1111-1111-111111111111",
                "amount", "10.00",
                "cardId", "22222222-2222-2222-2222-222222222222",
                "currency", "CNY",
                "sourceRef", "receipt-1")));
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        verify(transactionService).submit(any());
    }

    @Test
    void routesAnOfflineConsumptionToReviewWithoutStartingASecondOnlineDebit() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\",\"mode\":\"OFFLINE\","
                + "\"reservationId\":\"44444444-4444-4444-8444-444444444444\",\"tokenVersion\":3}";
        String body = event(payload);
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<OfflineAcceptedDTO> request = ArgumentCaptor.forClass(OfflineAcceptedDTO.class);
        verify(offlineReviewService).register(request.capture());
        assertThat(request.getValue().operationId())
                .isEqualTo("school-a:terminal-a:33333333-3333-3333-3333-333333333333");
        assertThat(request.getValue().reservationId())
                .isEqualTo(UUID.fromString("44444444-4444-4444-8444-444444444444"));
        assertThat(request.getValue().tokenVersion()).isEqualTo(3L);
        verify(transactionService, never()).submit(any());
        verify(inboxMapper).processed(eq("33333333-3333-3333-3333-333333333333"), any());
    }

    @Test
    void reusesAnExistingOnlineOperationWhenAnOfflineRetryArrives() {
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\",\"mode\":\"OFFLINE\","
                + "\"reservationId\":\"44444444-4444-4444-8444-444444444444\",\"tokenVersion\":3}";
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        when(transactionService.find(any())).thenReturn(org.mockito.Mockito.mock(
                com.onecard.transaction.entity.TransactionDebit.class));

        handler.handle(event(payload).getBytes(StandardCharsets.UTF_8));

        verify(transactionService).submit(any());
        verify(offlineReviewService).registerOnlineReconciliation(any());
    }

    @Test
    void persistsOfflineConsumptionInTheReviewTableWithoutCreatingAnOnlineDebit() throws Exception {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_offline_route_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        DeviceConsumptionInboxMapper inbox = new DeviceConsumptionInboxMapper(jdbc);
        TransactionDebitService online = new TransactionDebitService(new TransactionDebitMapper(jdbc),
                org.mockito.Mockito.mock(TransactionRiskGate.class), org.mockito.Mockito.mock(AccountServiceClient.class));
        OfflineReviewService offline = new OfflineReviewService(new OfflineTransactionMapper(jdbc),
                org.mockito.Mockito.mock(AccountServiceClient.class), org.mockito.Mockito.mock(TransactionRiskGate.class), online);
        DeviceConsumptionEventHandler eventHandler = new DeviceConsumptionEventHandler(JSON_MAPPER, inbox, online, offline);
        String payload = "{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"offline-receipt\",\"mode\":\"OFFLINE\","
                + "\"reservationId\":\"44444444-4444-4444-8444-444444444444\",\"tokenVersion\":3}";

        assertThat(eventHandler.handle(event(payload).getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        assertThat(jdbc.queryForObject("SELECT state FROM offline_transaction WHERE operation_id = ?", String.class,
                "school-a:terminal-a:33333333-3333-3333-3333-333333333333"))
                .isEqualTo("HOLD_PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transaction_debit", Integer.class)).isZero();
        source.destroy();
    }

    @Test
    void onlineTimeoutFallsBackToOfflineAndReconcilesTheSameOperationAfterRecovery() throws Exception {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_online_offline_recovery_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        DeviceConsumptionInboxMapper inboxMapper = new DeviceConsumptionInboxMapper(jdbc);
        TransactionDebitMapper debitMapper = new TransactionDebitMapper(jdbc);
        OfflineTransactionMapper offlineMapper = new OfflineTransactionMapper(jdbc);
        TransactionRiskGate risk = org.mockito.Mockito.mock(TransactionRiskGate.class);
        AccountServiceClient account = org.mockito.Mockito.mock(AccountServiceClient.class);
        TransactionDebitService debitService = new TransactionDebitService(debitMapper, risk, account);
        OfflineReviewService offlineReview = new OfflineReviewService(offlineMapper, account, risk, debitService);
        DeviceConsumptionEventHandler eventHandler = new DeviceConsumptionEventHandler(JSON_MAPPER, inboxMapper,
                debitService, offlineReview);
        UUID accountId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID cardId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID reservationId = UUID.fromString("44444444-4444-4444-8444-444444444444");
        String operationId = "school-a:terminal-a:33333333-3333-3333-3333-333333333333";
        String identity = "\"accountId\":\"" + accountId + "\",\"cardId\":\"" + cardId
                + "\",\"amount\":\"10.00\",\"currency\":\"CNY\",\"sourceRef\":\"receipt-1\","
                + "\"reservationId\":\"" + reservationId + "\",\"tokenVersion\":3";
        String onlineBody = event("{" + identity + ",\"mode\":\"ONLINE\"}");
        String offlineBody = event("{" + identity + ",\"mode\":\"OFFLINE\"}");
        UUID journalId = UUID.randomUUID();
        ReservationVO activeReservation = new ReservationVO(reservationId, accountId, cardId, "terminal-a", "10.00",
                "10.00", com.onecard.account.api.dto.CurrencyCode.CNY, 3,
                java.time.Instant.parse("2027-01-01T00:00:00Z"), ReservationStatus.ACTIVE);
        when(account.getReservation(reservationId)).thenReturn(Result.success(activeReservation));
        when(risk.evaluate(any())).thenAnswer(invocation -> {
            var request = (com.onecard.risk.api.dto.EvaluateRiskDTO) invocation.getArgument(0);
            return Result.success(new RiskDecisionVO(request.operationId(), RiskDecision.PASS, "test", 1,
                    request.occurredAt(), true));
        });
        when(account.submitDebitCommand(any())).thenReturn(Result.failure("ACCOUNT_UNAVAILABLE", "timeout"));

        assertThat(eventHandler.handle(onlineBody.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        assertThat(debitMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.DEBIT_UNKNOWN);

        assertThat(eventHandler.handle(offlineBody.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        assertThat(offlineMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.OfflineTransaction.State.ONLINE_PENDING);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transaction_debit WHERE operation_id = ?", Integer.class,
                operationId)).isEqualTo(1);
        verify(account, never()).releaseReservation(any(), any());

        when(account.getDebitCommand(operationId)).thenReturn(Result.success(new DebitCommandVO(operationId, accountId,
                "10.00", com.onecard.account.api.dto.CurrencyCode.CNY, DebitCommandStatus.POSTED, null, journalId)));
        assertThat(debitService.advance(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        when(risk.confirm(eq(operationId), any())).thenReturn(Result.success(new RiskDecisionVO(operationId,
                RiskDecision.PASS, "POSTED", 1, debitMapper.find(operationId).occurredAt(), false)));
        assertThat(debitService.advance(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.COMPLETED);
        ReservationVO releasedReservation = new ReservationVO(reservationId, accountId, cardId, "terminal-a", "10.00",
                "0.00", com.onecard.account.api.dto.CurrencyCode.CNY, 3,
                java.time.Instant.parse("2027-01-01T00:00:00Z"), ReservationStatus.PARTIALLY_CLOSED);
        when(account.releaseReservation(eq(reservationId), any())).thenReturn(Result.success(releasedReservation));

        assertThat(offlineReview.advance(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.OfflineTransaction.State.RECONCILED);
        var release = org.mockito.ArgumentCaptor.forClass(ReleaseReservationDTO.class);
        verify(account).releaseReservation(eq(reservationId), release.capture());
        assertThat(release.getValue().operationId()).startsWith("offline-reconcile:");
        assertThat(debitMapper.find(operationId).journalId()).isEqualTo(journalId);
        assertThat(jdbc.queryForObject("SELECT processing_mode FROM device_consumption_inbox WHERE message_id = ?",
                String.class, "33333333-3333-3333-3333-333333333333")).isEqualTo("OFFLINE");
        source.destroy();
    }

    @Test
    void doesNotRepeatAProcessedMessage() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(any(), any(), any(), anyLong(), any(), any(), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.DUPLICATE);

        handler.handle(body.getBytes(StandardCharsets.UTF_8));

        verify(transactionService, never()).submit(any());
    }

    @Test
    void recordsInboxFailureAndLeavesTheEventUnprocessedWhenDebitFails() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}");
        when(inboxMapper.claim(eq("33333333-3333-3333-3333-333333333333"), eq("school-a"), eq("terminal-a"),
                eq(7L), any(), eq("school-a:terminal-a:33333333-3333-3333-3333-333333333333"), any(), any()))
                .thenReturn(DeviceConsumptionInboxMapper.Claim.NEW);
        doThrow(new IllegalStateException("transaction service unavailable"))
                .when(transactionService).submit(any());

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unavailable");

        verify(inboxMapper).failed(eq("33333333-3333-3333-3333-333333333333"),
                eq("IllegalStateException"), any());
        verify(inboxMapper, never()).processed(any(), any());
    }

    @Test
    void rejectsAChangedPayloadDigest() {
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\"}").replace("payloadDigest\":\"", "payloadDigest\":\"a");

        assertThatThrownBy(() -> handler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("payload digest");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
    }

    @Test
    void rejectsAnEventLargerThanTheDeviceProtocolLimit() {
        byte[] oversizedEvent = new byte[256 * 1024 + 1];

        assertThatThrownBy(() -> handler.handle(oversizedEvent))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("256 KiB");
        verify(inboxMapper, never()).claim(any(), any(), any(), anyLong(), any(), any(), any());
        verify(transactionService, never()).submit(any());
    }

    @Test
    void recoveryCompletesAConsumptionEventAfterTransientRiskConfirmationFailure() throws Exception {
        var source = new SingleConnectionDataSource("jdbc:h2:mem:device_consumption_recovery_"
                + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "", true);
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(source);
        DeviceConsumptionInboxMapper inboxMapper = new DeviceConsumptionInboxMapper(jdbc);
        TransactionDebitMapper debitMapper = new TransactionDebitMapper(jdbc);
        TransactionRiskGate risk = org.mockito.Mockito.mock(TransactionRiskGate.class);
        AccountServiceClient account = org.mockito.Mockito.mock(AccountServiceClient.class);
        TransactionDebitService debitService = new TransactionDebitService(debitMapper, risk, account);
        OfflineReviewService offlineReview = new OfflineReviewService(new OfflineTransactionMapper(jdbc), account, risk, debitService);
        DeviceConsumptionEventHandler eventHandler = new DeviceConsumptionEventHandler(JsonMapper.builder().build(),
                inboxMapper, debitService, offlineReview);
        String body = event("{\"accountId\":\"11111111-1111-1111-1111-111111111111\","
                + "\"cardId\":\"22222222-2222-2222-2222-222222222222\",\"amount\":\"10.00\","
                + "\"currency\":\"CNY\",\"sourceRef\":\"recovery-receipt\"}");
        String operationId = "school-a:terminal-a:33333333-3333-3333-3333-333333333333";
        UUID journalId = UUID.randomUUID();
        when(risk.evaluate(any())).thenAnswer(invocation -> {
            var request = (com.onecard.risk.api.dto.EvaluateRiskDTO) invocation.getArgument(0);
            return Result.success(new RiskDecisionVO(request.operationId(), RiskDecision.PASS, "test", 1,
                    request.occurredAt(), true));
        });
        when(account.submitDebitCommand(any())).thenAnswer(invocation -> {
            DebitFundsDTO request = invocation.getArgument(0);
            return Result.success(new DebitCommandVO(request.operationId(), request.accountId(), request.amount(),
                    request.currency(), DebitCommandStatus.POSTED, null, journalId));
        });
        when(risk.confirm(eq(operationId), any())).thenReturn(Result.failure("RISK_UNAVAILABLE", "timeout"),
                Result.success(new RiskDecisionVO(operationId, RiskDecision.PASS, "POSTED", 1,
                        java.time.Instant.now(), false)));

        assertThat(eventHandler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.PROCESSED);
        assertThat(debitMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.POSTED_PENDING_CONFIRMATION);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM device_consumption_inbox WHERE message_id = ?",
                String.class, "33333333-3333-3333-3333-333333333333")).isEqualTo("PROCESSED");

        new TransactionRecoveryService(debitMapper, debitService,
                Clock.offset(Clock.systemUTC(), Duration.ofSeconds(31))).recoverNext();

        assertThat(debitMapper.find(operationId).state())
                .isEqualTo(com.onecard.transaction.entity.TransactionDebit.State.COMPLETED);
        assertThat(eventHandler.handle(body.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(DeviceConsumptionEventHandler.HandleResult.DUPLICATE);
        verify(account).submitDebitCommand(any());
        verify(risk, org.mockito.Mockito.times(2)).confirm(eq(operationId), any());
        source.destroy();
    }

    private static String event(String payload) {
        try {
            return event(payload, DeviceConsumptionDigest.calculate(JSON_MAPPER.readTree(payload), JSON_MAPPER));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String event(String payload, String digest) {
        return "{\"tenantId\":\"school-a\",\"terminalId\":\"terminal-a\","
                + "\"messageId\":\"33333333-3333-3333-3333-333333333333\",\"schemaVersion\":1,"
                + "\"localSeqNo\":7,\"payloadDigest\":\"" + digest + "\","
                + "\"issuedAt\":\"2026-11-30T00:00:00Z\",\"occurredAt\":\"2026-11-30T00:00:00Z\","
                + "\"eventType\":\"CONSUMPTION\",\"payload\":" + payload + "}";
    }

    private static String canonicalPayload(String... fields) {
        StringBuilder result = new StringBuilder("{");
        for (int index = 0; index < fields.length; index += 2) {
            if (index > 0) result.append(',');
            result.append('"').append(fields[index]).append("\":\"").append(fields[index + 1]).append('"');
        }
        return result.append('}').toString();
    }

    private static String canonical(JsonNode value) {
        if (value == null || value.isNull()) return "null";
        if (value.isObject()) {
            List<String> fields = new ArrayList<>();
            for (var property : value.properties()) fields.add(property.getKey());
            fields.sort(String::compareTo);
            StringBuilder result = new StringBuilder("{");
            for (int index = 0; index < fields.size(); index++) {
                if (index > 0) result.append(',');
                String field = fields.get(index);
                result.append(JSON_MAPPER.writeValueAsString(field)).append(':')
                        .append(canonical(value.get(field)));
            }
            return result.append('}').toString();
        }
        if (value.isArray()) {
            StringBuilder result = new StringBuilder("[");
            for (int index = 0; index < value.size(); index++) {
                if (index > 0) result.append(',');
                result.append(canonical(value.get(index)));
            }
            return result.append(']').toString();
        }
        return JSON_MAPPER.writeValueAsString(value);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
