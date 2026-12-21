package com.onecard.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.AlipayClientFactory;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.dto.PaymentChannelConfigurationDTO;
import com.onecard.payment.entity.PaymentChannelConfiguration;
import com.onecard.payment.mapper.PaymentChannelConfigurationMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentChannelConfigurationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");

    private PaymentChannelConfigurationMapper mapper;
    private PaymentChannelRegistry channels;
    private PaymentChannelProperties properties;
    private AlipayClientFactory alipayClients;
    private PaymentChannelConfigurationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(PaymentChannelConfigurationMapper.class);
        channels = mock(PaymentChannelRegistry.class);
        properties = new PaymentChannelProperties();
        alipayClients = mock(AlipayClientFactory.class);
        service = new PaymentChannelConfigurationService(mapper, channels, properties, alipayClients,
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(channels.supports(any())).thenReturn(true);
        when(mapper.list()).thenReturn(List.of());
    }

    @Test
    void createsDisabledChannelAndRefreshesRuntimeRegistry() {
        when(mapper.list()).thenReturn(List.of(storedConfiguration()));
        when(mapper.find("ALIPAY_PRECREATE_CAMPUS")).thenReturn(storedConfiguration());
        when(channels.replacePersistedProfiles(any())).thenReturn(java.util.Set.of("ALIPAY_PRECREATE_CAMPUS"));

        var saved = service.save("ALIPAY_PRECREATE_CAMPUS", request(false, null), "admin-1");

        assertThat(saved.channelId()).isEqualTo("ALIPAY_PRECREATE_CAMPUS");
        assertThat(saved.enabled()).isFalse();
        verify(mapper).insert(any(), eq("admin-1"), eq(NOW));
        verify(channels).replacePersistedProfiles(any());
        verify(alipayClients).invalidate("ALIPAY_PRECREATE_CAMPUS");
    }

    @Test
    void replaysAnIdenticalCreateWithoutChangingTheSavedConfiguration() {
        when(mapper.insert(any(), eq("admin-1"), eq(NOW))).thenThrow(
                new org.springframework.dao.DuplicateKeyException("already saved"));
        when(mapper.find("ALIPAY_PRECREATE_CAMPUS")).thenReturn(storedConfiguration());
        when(mapper.list()).thenReturn(List.of(storedConfiguration()));

        var saved = service.save("ALIPAY_PRECREATE_CAMPUS", request(false, null), "admin-1");

        assertThat(saved.revision()).isEqualTo(1);
        assertThat(saved.createdBy()).isEqualTo("admin-1");
        verify(mapper).insert(any(), eq("admin-1"), eq(NOW));
        verify(mapper, never()).update(any(), any(), anyLong(), any());
    }

    @Test
    void refusesToEnableChannelUntilRuntimeCredentialsAreConfigured() {
        assertThatThrownBy(() -> service.save("ALIPAY_PRECREATE_CAMPUS", request(true, null), "admin-1"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("credentials");

        verify(mapper, never()).insert(any(), any(), any());
        verify(mapper, never()).update(any(), any(), anyLong(), any());
    }

    @Test
    void rejectsUpdateWhenAnotherAdministratorChangedTheConfiguration() {
        assertThatThrownBy(() -> service.save("ALIPAY_PRECREATE_CAMPUS", request(false, 3L), "admin-2"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("changed");

        verify(mapper).update(any(), eq("admin-2"), eq(3L), eq(NOW));
    }

    @Test
    void listsRuntimeChannelsWithoutQueryingDatabaseWhenDatabaseIsDisabled() {
        PaymentChannelProfile runtimeProfile = new PaymentChannelProfile("ALIPAY_PRECREATE_DEV",
                PaymentProvider.ALIPAY, "ALIPAY_PRECREATE", PaymentEnvironment.SANDBOX,
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "", "env:ALIPAY_APP_PRIVATE_KEY",
                "env:ALIPAY_PUBLIC_KEY", "/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_DEV/callbacks",
                "QUERY_BY_ORDER_NO", "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01",
                "env:ALIPAY_PUBLIC_KEY", "PROVIDER", false, null);
        when(channels.profiles()).thenReturn(Map.of(runtimeProfile.channelId(), runtimeProfile));
        PaymentChannelConfigurationService statelessService = new PaymentChannelConfigurationService(mapper, channels,
                properties, alipayClients, Clock.fixed(NOW, ZoneOffset.UTC), false);

        var result = statelessService.list();

        assertThat(result).singleElement().satisfies(channel -> {
            assertThat(channel.channelId()).isEqualTo("ALIPAY_PRECREATE_DEV");
            assertThat(channel.revision()).isZero();
        });
        verify(mapper, never()).list();
    }

    @Test
    void refusesToSaveChannelConfigurationWhenDatabaseIsDisabled() {
        PaymentChannelConfigurationService statelessService = new PaymentChannelConfigurationService(mapper, channels,
                properties, alipayClients, Clock.fixed(NOW, ZoneOffset.UTC), false);

        assertThatThrownBy(() -> statelessService.save("ALIPAY_PRECREATE_CAMPUS", request(false, null), "admin-1"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("require the payment database");

        verify(mapper, never()).insert(any(), any(), any());
        verify(mapper, never()).update(any(), any(), anyLong(), any());
    }

    private static PaymentChannelConfigurationDTO request(boolean enabled, Long revision) {
        return new PaymentChannelConfigurationDTO(PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "merchant-test",
                "https://payments.example.edu/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_CAMPUS/callbacks",
                "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01", enabled, revision);
    }

    private static PaymentChannelConfiguration storedConfiguration() {
        return new PaymentChannelConfiguration("ALIPAY_PRECREATE_CAMPUS", PaymentProvider.ALIPAY,
                "ALIPAY_PRECREATE", PaymentEnvironment.SANDBOX,
                "https://openapi-sandbox.dl.alipaydev.com/gateway.do", "merchant-test",
                "env:ALIPAY_APP_PRIVATE_KEY", "env:ALIPAY_PUBLIC_KEY",
                "/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_CAMPUS/callbacks",
                "https://payments.example.edu/api/payment-adapter/channel/v1/ALIPAY_PRECREATE_CAMPUS/callbacks",
                "QUERY_BY_ORDER_NO", "REFUND_BY_REQUEST_NO", "alipay-sandbox-v1", "0.01",
                "env:ALIPAY_PUBLIC_KEY", "PROVIDER", false, 1, "admin-1", "admin-1", NOW, NOW);
    }
}
