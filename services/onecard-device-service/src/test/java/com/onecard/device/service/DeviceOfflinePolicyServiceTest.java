package com.onecard.device.service;

import com.onecard.account.api.AccountServiceClient;
import com.onecard.account.api.dto.CurrencyCode;
import com.onecard.account.api.dto.ReservationStatus;
import com.onecard.account.api.dto.ReservationVO;
import com.onecard.account.api.dto.ReleaseReservationDTO;
import com.onecard.common.result.Result;
import com.onecard.device.api.dto.DeviceProtocol;
import com.onecard.device.api.dto.DeviceStatus;
import com.onecard.device.api.dto.DeviceType;
import com.onecard.device.dto.SetDeviceOfflinePolicyDTO;
import com.onecard.device.entity.DeviceRecord;
import com.onecard.device.entity.DeviceOfflinePolicyRecord;
import com.onecard.device.mapper.DeviceAuditMapper;
import com.onecard.device.mapper.DeviceOfflinePolicyMapper;
import com.onecard.device.mapper.DeviceRegistryMapper;
import com.onecard.device.vo.DeviceOfflinePolicyVO;
import com.onecard.device.vo.DeviceOfflinePolicyConfigurationVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceOfflinePolicyServiceTest {

    private static final String TENANT_ID = "school-a";
    private static final String TERMINAL_ID = "terminal-a";
    private static final UUID ACCOUNT_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CARD_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID RESERVATION_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final Instant NOW = Instant.parse("2026-12-08T00:00:00Z");

    @Mock private DeviceOfflinePolicyMapper policies;
    @Mock private DeviceRegistryMapper devices;
    @Mock private DeviceAuditMapper audit;
    @Mock private AccountServiceClient account;
    @Mock private DevicePayloadCodec codec;

    private final JsonMapper json = JsonMapper.builder().build();
    private DeviceOfflinePolicyService service;

    @BeforeEach
    void setUp() {
        service = new DeviceOfflinePolicyService(policies, devices, audit, account, codec, json,
                Clock.fixed(NOW, java.time.ZoneOffset.UTC));
    }

    @Test
    void storesPolicyFromAnActiveMatchingAccountReservationAndReturnsCurrentBalance() throws Exception {
        when(devices.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(activeDevice());
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, true)).thenReturn(null);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation("8.00",
                ReservationStatus.ACTIVE, NOW.plusSeconds(3600))));
        when(codec.canonicalJson(any())).thenReturn("[]");
        SetDeviceOfflinePolicyDTO request = policyRequest(1, "5.00");

        DeviceOfflinePolicyVO policy = service.set(TENANT_ID, TERMINAL_ID, CARD_ID, request, "ops-client");

        assertThat(policy.policyVersion()).isEqualTo(1);
        assertThat(policy.poolLimitMinor()).isEqualTo("800");
        assertThat(policy.remainingMinor()).isEqualTo("800");
        assertThat(policy.maxTransactionMinor()).isEqualTo("500");
        assertThat(policy.tokenVersion()).isEqualTo(3);
        verify(policies).insert(any(DeviceOfflinePolicyRecord.class), eq(NOW));
        verify(audit).append(eq(TENANT_ID), eq(TERMINAL_ID), eq("ops-client"),
                eq("DEVICE_OFFLINE_POLICY_UPDATED"), eq("SUCCESS"), isNull(), any());
    }

    @Test
    void refusesToConfigureAnExpiredOrMismatchedReservation() throws Exception {
        when(devices.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(activeDevice());
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation("8.00",
                ReservationStatus.ACTIVE, NOW.minusSeconds(1))));
        when(codec.canonicalJson(any())).thenReturn("[]");

        assertThatThrownBy(() -> service.set(TENANT_ID, TERMINAL_ID, CARD_ID,
                policyRequest(1, "5.00"), "ops-client"))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("reservation");

        verify(policies, never()).insert(any(), any());
    }

    @Test
    void readsRemainingAmountFromTheAccountReservationInsteadOfTheStoredSnapshot() {
        var stored = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID, CARD_ID, RESERVATION_ID,
                2, new BigDecimal("5.00"), "[]");
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, false)).thenReturn(stored);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation("8.00",
                ReservationStatus.PARTIALLY_CLOSED, "3.25", NOW.plusSeconds(3600))));

        DeviceOfflinePolicyVO policy = service.get(TENANT_ID, TERMINAL_ID, CARD_ID);

        assertThat(policy.remainingMinor()).isEqualTo("325");
        assertThat(policy.policyVersion()).isEqualTo(2);
    }

    @Test
    void acceptsPermanentReservationsForOfflinePolicy() throws Exception {
        when(devices.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(activeDevice());
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, true)).thenReturn(null);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation("8.00",
                ReservationStatus.ACTIVE, null)));
        when(codec.canonicalJson(any())).thenReturn("[]");

        DeviceOfflinePolicyVO policy = service.set(TENANT_ID, TERMINAL_ID, CARD_ID,
                policyRequest(1, "5.00"), "ops-client");

        assertThat(policy.expiresAt()).isNull();
        assertThat(policy.remainingMinor()).isEqualTo("800");
    }

    @Test
    void releasesRemainingExpiredReservationAfterTerminalReconciliation() {
        ReservationVO expired = reservation("8.00", ReservationStatus.PARTIALLY_CLOSED, "3.25",
                NOW.minusSeconds(1));
        ReservationVO released = reservation("8.00", ReservationStatus.RELEASED, "0.00",
                NOW.minusSeconds(1));
        DeviceOfflinePolicyRecord stored = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID,
                CARD_ID, RESERVATION_ID, 2, new BigDecimal("5.00"), "[]");
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, false)).thenReturn(stored);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(expired));
        when(account.releaseReservation(eq(RESERVATION_ID), any())).thenReturn(Result.success(released));

        var result = service.releaseExpiredAfterReconciliation(TENANT_ID, TERMINAL_ID, CARD_ID, RESERVATION_ID);

        assertThat(result.status()).isEqualTo("RELEASED");
        assertThat(result.remainingAmount()).isEqualTo("0.00");
        verify(account).releaseReservation(eq(RESERVATION_ID), org.mockito.ArgumentMatchers.argThat(request ->
                request.amount().equals("3.25") && request.operationId().startsWith("device-expiry:")));
    }

    @Test
    void doesNotReleasePermanentReservationAfterTerminalReconciliation() {
        DeviceOfflinePolicyRecord stored = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID,
                CARD_ID, RESERVATION_ID, 2, new BigDecimal("5.00"), "[]");
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, false)).thenReturn(stored);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation("8.00",
                ReservationStatus.ACTIVE, null)));

        var result = service.releaseExpiredAfterReconciliation(TENANT_ID, TERMINAL_ID, CARD_ID, RESERVATION_ID);

        assertThat(result.status()).isEqualTo("ACTIVE");
        assertThat(result.remainingAmount()).isEqualTo("8.00");
        verify(account, never()).releaseReservation(any(), any());
    }

    @Test
    void permitsReservationRotationOnlyAfterThePreviousPoolIsDepleted() throws Exception {
        UUID nextReservationId = UUID.fromString("44444444-4444-4444-8444-444444444444");
        DeviceOfflinePolicyRecord existing = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID,
                CARD_ID, RESERVATION_ID, 1, new BigDecimal("5.00"), "[]");
        when(devices.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(activeDevice());
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, true)).thenReturn(existing);
        when(account.getReservation(nextReservationId)).thenReturn(Result.success(reservation(nextReservationId,
                "8.00", "8.00", ReservationStatus.ACTIVE, NOW.plusSeconds(3600))));
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation(RESERVATION_ID,
                "8.00", "0.00", ReservationStatus.RELEASED, NOW.plusSeconds(3600))));
        when(codec.canonicalJson(any())).thenReturn("[]");

        DeviceOfflinePolicyVO policy = service.set(TENANT_ID, TERMINAL_ID, CARD_ID,
                policyRequest(2, "5.00", nextReservationId), "ops-client");

        assertThat(policy.policyVersion()).isEqualTo(2);
        assertThat(policy.reservationId()).isEqualTo(nextReservationId);
        verify(policies).update(eq(new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID, CARD_ID,
                nextReservationId, 2, new BigDecimal("5.00"), "[]")), eq(NOW));
    }

    @Test
    void refusesReservationRotationWhileThePreviousPoolStillHasFunds() throws Exception {
        UUID nextReservationId = UUID.fromString("44444444-4444-4444-8444-444444444444");
        DeviceOfflinePolicyRecord existing = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID,
                CARD_ID, RESERVATION_ID, 1, new BigDecimal("5.00"), "[]");
        when(devices.findForUpdate(TENANT_ID, TERMINAL_ID)).thenReturn(activeDevice());
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, true)).thenReturn(existing);
        when(account.getReservation(nextReservationId)).thenReturn(Result.success(reservation(nextReservationId,
                "8.00", "8.00", ReservationStatus.ACTIVE, NOW.plusSeconds(3600))));
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation(RESERVATION_ID,
                "8.00", "1.00", ReservationStatus.PARTIALLY_CLOSED, NOW.plusSeconds(3600))));
        when(codec.canonicalJson(any())).thenReturn("[]");

        assertThatThrownBy(() -> service.set(TENANT_ID, TERMINAL_ID, CARD_ID,
                policyRequest(2, "5.00", nextReservationId), "ops-client"))
                .isInstanceOf(com.onecard.common.exception.BizException.class)
                .hasMessageContaining("depleted");

        verify(policies, never()).update(any(), any());
    }

    @Test
    void returnsConfigurationVersionAndReservationStatusForAdministrators() {
        DeviceOfflinePolicyRecord existing = new DeviceOfflinePolicyRecord(TENANT_ID, TERMINAL_ID, ACCOUNT_ID,
                CARD_ID, RESERVATION_ID, 4, new BigDecimal("5.00"), "[]");
        when(policies.find(TENANT_ID, TERMINAL_ID, CARD_ID, false)).thenReturn(existing);
        when(account.getReservation(RESERVATION_ID)).thenReturn(Result.success(reservation(RESERVATION_ID,
                "8.00", "0.00", ReservationStatus.RELEASED, NOW.plusSeconds(3600))));

        DeviceOfflinePolicyConfigurationVO configuration = service.getConfiguration(TENANT_ID, TERMINAL_ID, CARD_ID);

        assertThat(configuration.policyVersion()).isEqualTo(4);
        assertThat(configuration.reservationId()).isEqualTo(RESERVATION_ID);
        assertThat(configuration.reservationStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(configuration.remainingAmount()).isEqualTo("0.00");
    }

    private static SetDeviceOfflinePolicyDTO policyRequest(long version, String maximum) throws Exception {
        return policyRequest(version, maximum, RESERVATION_ID);
    }

    private static SetDeviceOfflinePolicyDTO policyRequest(long version, String maximum, UUID reservationId)
            throws Exception {
        JsonMapper mapper = JsonMapper.builder().build();
        return new SetDeviceOfflinePolicyDTO(ACCOUNT_ID, reservationId, version, maximum,
                mapper.readTree("[{\"cardId\":\"" + CARD_ID + "\",\"reason\":\"LOSS_REPORT\",\"mode\":3}]"));
    }

    private static DeviceRecord activeDevice() {
        return new DeviceRecord(TENANT_ID, TERMINAL_ID, DeviceType.CONSUMPTION, DeviceProtocol.HTTP_JSON,
                "a".repeat(64), "01A4F0", NOW.plusSeconds(100000), DeviceStatus.ACTIVE, NOW, NOW);
    }

    private static ReservationVO reservation(String amount, ReservationStatus status, String remaining,
            Instant expiresAt) {
        return new ReservationVO(RESERVATION_ID, ACCOUNT_ID, CARD_ID, TERMINAL_ID, amount, remaining,
                CurrencyCode.CNY, 3, expiresAt, status);
    }

    private static ReservationVO reservation(UUID reservationId, String amount, String remaining,
            ReservationStatus status, Instant expiresAt) {
        return new ReservationVO(reservationId, ACCOUNT_ID, CARD_ID, TERMINAL_ID, amount, remaining,
                CurrencyCode.CNY, 3, expiresAt, status);
    }

    private static ReservationVO reservation(String amount, ReservationStatus status, Instant expiresAt) {
        return reservation(amount, status, amount, expiresAt);
    }
}
