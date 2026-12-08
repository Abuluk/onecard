package com.onecard.device.api;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DeviceConsumptionDigestTest {

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void digestStaysStableWhenDeliveryModeAndOfflineAuthorizationChange() {
        var online = json.readTree("""
                {"accountId":"11111111-1111-4111-8111-111111111111","amount":"1.00",
                 "cardId":"22222222-2222-4222-8222-222222222222","currency":"CNY",
                 "sourceRef":"receipt-1","mode":"ONLINE"}
                """);
        var offline = json.readTree("""
                {"tokenVersion":4,"sourceRef":"receipt-1","reservationId":"33333333-3333-4333-8333-333333333333",
                 "currency":"CNY","cardId":"22222222-2222-4222-8222-222222222222","mode":"OFFLINE",
                 "amount":"1.00","accountId":"11111111-1111-4111-8111-111111111111"}
                """);

        assertThat(DeviceConsumptionDigest.calculate(online, json))
                .isEqualTo(DeviceConsumptionDigest.calculate(offline, json));

        offline = json.readTree(offline.toString().replace("1.00", "2.00"));
        assertThat(DeviceConsumptionDigest.calculate(offline, json))
                .isNotEqualTo(DeviceConsumptionDigest.calculate(online, json));
    }
}
