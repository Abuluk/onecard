package com.onecard.payment.config;

import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayConfig;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.internal.util.AlipayLogger;
import com.onecard.common.exception.BizException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class AlipayClientFactory {
    private final PaymentChannelProperties properties;
    private final ConcurrentHashMap<String, AlipayClient> clients = new ConcurrentHashMap<>();

    public AlipayClientFactory(PaymentChannelProperties properties) {
        this.properties = properties;
        AlipayLogger.setNeedEnableLogger(false);
    }

    public AlipayClient forProfile(PaymentChannelProfile profile) {
        PaymentChannelProperties.AlipayProperties alipay = properties.getAlipay();
        if (isBlank(alipay.getAppId()) || isBlank(alipay.getPrivateKey())
                || isBlank(alipay.getAlipayPublicKey()) || isBlank(alipay.getSellerId())) {
            throw new BizException("ALIPAY_CONFIGURATION_MISSING", "Alipay sandbox credentials are not configured");
        }
        return clients.computeIfAbsent(profile.channelId(), ignored -> createClient(profile, alipay));
    }

    public void invalidate(String channelId) {
        clients.remove(channelId);
    }

    private static AlipayClient createClient(PaymentChannelProfile profile,
            PaymentChannelProperties.AlipayProperties properties) {
        AlipayConfig config = new AlipayConfig();
        config.setServerUrl(profile.endpointRef());
        config.setAppId(properties.getAppId());
        config.setPrivateKey(properties.getPrivateKey());
        config.setAlipayPublicKey(properties.getAlipayPublicKey());
        config.setFormat("json");
        config.setCharset("UTF-8");
        config.setSignType("RSA2");
        config.setConnectTimeout(5_000);
        config.setReadTimeout(12_000);
        try {
            return new DefaultAlipayClient(config);
        } catch (AlipayApiException invalidConfiguration) {
            throw new IllegalStateException("Alipay SDK client configuration is invalid", invalidConfiguration);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
