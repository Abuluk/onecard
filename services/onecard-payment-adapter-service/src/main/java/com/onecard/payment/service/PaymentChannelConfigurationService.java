package com.onecard.payment.service;

import com.onecard.common.exception.BizException;
import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.AlipayClientFactory;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.config.PaymentChannelProperties;
import com.onecard.payment.config.PaymentChannelRegistry;
import com.onecard.payment.dto.PaymentChannelConfigurationDTO;
import com.onecard.payment.entity.PaymentChannelConfiguration;
import com.onecard.payment.mapper.PaymentAdminAuditMapper;
import com.onecard.payment.mapper.PaymentChannelConfigurationMapper;
import com.onecard.payment.vo.PaymentChannelConfigurationVO;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class PaymentChannelConfigurationService {
    private static final String ALIPAY_PRIVATE_KEY_REF = "env:ALIPAY_APP_PRIVATE_KEY";
    private static final String ALIPAY_PUBLIC_KEY_REF = "env:ALIPAY_PUBLIC_KEY";

    private final PaymentChannelConfigurationMapper mapper;
    private final PaymentChannelRegistry channels;
    private final PaymentChannelProperties properties;
    private final AlipayClientFactory alipayClients;
    private final Clock clock;
    private final PaymentAdminAuditMapper audit;
    private final boolean databaseEnabled;

    @Autowired
    public PaymentChannelConfigurationService(PaymentChannelConfigurationMapper mapper,
            PaymentChannelRegistry channels, PaymentChannelProperties properties, AlipayClientFactory alipayClients,
            PaymentAdminAuditMapper audit, @Value("${onecard.payment.db.enabled:false}") boolean databaseEnabled) {
        this(mapper, channels, properties, alipayClients, Clock.systemUTC(), audit, databaseEnabled);
    }

    PaymentChannelConfigurationService(PaymentChannelConfigurationMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelProperties properties, AlipayClientFactory alipayClients, Clock clock) {
        this(mapper, channels, properties, alipayClients, clock, null, true);
    }

    PaymentChannelConfigurationService(PaymentChannelConfigurationMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelProperties properties, AlipayClientFactory alipayClients, Clock clock,
            boolean databaseEnabled) {
        this(mapper, channels, properties, alipayClients, clock, null, databaseEnabled);
    }

    PaymentChannelConfigurationService(PaymentChannelConfigurationMapper mapper, PaymentChannelRegistry channels,
            PaymentChannelProperties properties, AlipayClientFactory alipayClients, Clock clock,
            PaymentAdminAuditMapper audit, boolean databaseEnabled) {
        this.mapper = mapper;
        this.channels = channels;
        this.properties = properties;
        this.alipayClients = alipayClients;
        this.clock = clock;
        this.audit = audit;
        this.databaseEnabled = databaseEnabled;
    }

    public List<PaymentChannelConfigurationVO> list() {
        Map<String, PaymentChannelConfiguration> stored = new LinkedHashMap<>();
        if (databaseEnabled) {
            mapper.list().forEach(configuration -> stored.put(configuration.channelId(), configuration));
        }
        return channels.profiles().values().stream()
                .map(profile -> toView(profile, stored.get(profile.channelId())))
                .sorted(java.util.Comparator.comparing(PaymentChannelConfigurationVO::channelId))
                .toList();
    }

    @Transactional
    public PaymentChannelConfigurationVO save(String channelId, PaymentChannelConfigurationDTO request, String actor) {
        if (!databaseEnabled) {
            throw new BizException("CHANNEL_CONFIGURATION_STORAGE_UNAVAILABLE",
                    "Payment channel changes require the payment database");
        }
        PaymentChannelProfile profile = toProfile(channelId, request);
        validateSupported(profile);
        if (profile.enabled()) {
            profile.validate();
            if (!properties.hasAlipayCredentials()) {
                throw new BizException("CHANNEL_CREDENTIALS_MISSING",
                        "Configure Alipay sandbox credentials in the payment service environment before enabling this channel");
            }
        }

        var now = clock.instant();
        PaymentChannelConfiguration saved;
        if (request.revision() == null) {
            try {
                mapper.insert(profile, actor, now);
                saved = mapper.find(channelId);
            } catch (DuplicateKeyException conflict) {
                saved = mapper.find(channelId);
                if (saved == null || !saved.toProfile().equals(profile)) {
                    throw new BizException("CHANNEL_CONFIGURATION_CHANGED",
                            "Payment channel already exists with different settings");
                }
            } catch (DataIntegrityViolationException invalidConfiguration) {
                throw new BizException("CHANNEL_CONFIGURATION_INVALID",
                        "Payment channel configuration violates database constraints");
            }
        } else if (mapper.update(profile, actor, request.revision(), now) == 1) {
            saved = mapper.find(channelId);
        } else {
            saved = mapper.find(channelId);
            if (saved == null || !saved.toProfile().equals(profile)) {
                throw new BizException("CHANNEL_CONFIGURATION_CHANGED",
                        "Payment channel changed after it was loaded. Reload it before saving changes");
            }
        }

        if (saved == null) {
            throw new BizException("CHANNEL_CONFIGURATION_NOT_FOUND",
                    "Saved payment channel configuration could not be reloaded");
        }
        if (audit != null) {
            audit.record(null, actor, "PAYMENT_CHANNEL_CONFIGURATION_SAVED", "PAYMENT_CHANNEL", channelId,
                    "revision=" + saved.revision(), "SUCCESS", now);
        }
        refreshRegistry();
        return toView(saved.toProfile(), saved);
    }

    public void refreshRegistry() {
        Map<String, PaymentChannelProfile> persistedProfiles = new LinkedHashMap<>();
        for (PaymentChannelConfiguration configuration : mapper.list()) {
            PaymentChannelProfile profile = configuration.toProfile();
            if (profile.enabled() && !properties.hasAlipayCredentials()) {
                profile = profile.withEnabled(false);
            }
            persistedProfiles.put(profile.channelId(), profile);
        }
        channels.replacePersistedProfiles(persistedProfiles).forEach(alipayClients::invalidate);
    }

    private void validateSupported(PaymentChannelProfile profile) {
        if (profile.provider() != PaymentProvider.ALIPAY || profile.environment() != PaymentEnvironment.SANDBOX) {
            throw new BizException("CHANNEL_ADAPTER_UNAVAILABLE",
                    "Only the Alipay sandbox adapter is available for channel configuration");
        }
        if (!channels.supports(profile)) {
            throw new BizException("CHANNEL_ADAPTER_UNAVAILABLE",
                    "The payment service does not implement the selected product");
        }
    }

    private static PaymentChannelProfile toProfile(String channelId, PaymentChannelConfigurationDTO request) {
        return new PaymentChannelProfile(channelId, request.provider(), request.product(), request.environment(),
                request.endpointRef(), request.merchantRef(), ALIPAY_PRIVATE_KEY_REF, ALIPAY_PUBLIC_KEY_REF,
                "/api/payment-adapter/channel/v1/" + channelId + "/callbacks", "QUERY_BY_ORDER_NO",
                request.refundPolicy(), request.settlementRuleVersion(), request.approvedTestAmount(),
                ALIPAY_PUBLIC_KEY_REF, "PROVIDER", request.enabled(), request.notifyUrl());
    }

    private PaymentChannelConfigurationVO toView(PaymentChannelProfile profile,
            PaymentChannelConfiguration stored) {
        return new PaymentChannelConfigurationVO(profile.channelId(), profile.provider(), profile.product(),
                profile.environment(), profile.endpointRef(), profile.merchantRef(), profile.callbackPath(),
                profile.notifyUrl(), profile.queryPolicy(), profile.refundPolicy(), profile.settlementRuleVersion(),
                profile.approvedTestAmount(), profile.enabled(), channels.supports(profile),
                profile.provider() == PaymentProvider.ALIPAY && properties.hasAlipayCredentials(),
                stored == null ? 0 : stored.revision(), stored == null ? null : stored.createdBy(),
                stored == null ? null : stored.updatedBy(), stored == null ? null : stored.createTime(),
                stored == null ? null : stored.updateTime());
    }
}
