package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "onecard.payment")
public class PaymentChannelProperties {
    private Map<String, ChannelProfileProperties> channels = new LinkedHashMap<>();
    private CallbackProperties callback = new CallbackProperties();
    private AlipayProperties alipay = new AlipayProperties();

    public Map<String, ChannelProfileProperties> getChannels() {
        return channels;
    }

    public void setChannels(Map<String, ChannelProfileProperties> channels) {
        this.channels = channels == null ? new LinkedHashMap<>() : channels;
    }

    public CallbackProperties getCallback() {
        return callback;
    }

    public void setCallback(CallbackProperties callback) {
        this.callback = callback == null ? new CallbackProperties() : callback;
    }

    public AlipayProperties getAlipay() { return alipay; }
    public void setAlipay(AlipayProperties alipay) { this.alipay = alipay == null ? new AlipayProperties() : alipay; }

    public Map<String, PaymentChannelProfile> profiles() {
        if (callback.maxBodyBytes < 1 || callback.maxBodyBytes > 1_048_576) {
            throw new IllegalArgumentException("payment callback body limit must be 1..1048576 bytes");
        }
        if (callback.timestampSkewSeconds < 1 || callback.timestampSkewSeconds > 900) {
            throw new IllegalArgumentException("payment callback timestamp skew must be 1..900 seconds");
        }
        Map<String, PaymentChannelProfile> result = new LinkedHashMap<>();
        channels.forEach((channelId, value) -> {
            PaymentChannelProfile profile = value.toProfile(channelId);
            profile.validate();
            if (profile.enabled() && profile.provider() == PaymentProvider.ALIPAY) {
                requireAlipayCredential(alipay.appId, "app-id");
                requireAlipayCredential(alipay.privateKey, "private-key");
                requireAlipayCredential(alipay.alipayPublicKey, "alipay-public-key");
                requireAlipayCredential(alipay.sellerId, "seller-id");
                if (!profile.merchantRef().equals(alipay.sellerId)) {
                    throw new IllegalArgumentException("merchantRef must match the configured Alipay seller-id");
                }
            }
            result.put(channelId, profile);
        });
        return Map.copyOf(result);
    }

    private static void requireAlipayCredential(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("onecard.payment.alipay." + field + " is required for enabled Alipay channels");
        }
    }

    public boolean hasAlipayCredentials() {
        return !isBlank(alipay.appId) && !isBlank(alipay.privateKey) && !isBlank(alipay.alipayPublicKey)
                && !isBlank(alipay.sellerId);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public static class ChannelProfileProperties {
        private PaymentProvider provider;
        private String product;
        private PaymentEnvironment environment;
        private String endpointRef;
        private String merchantRef;
        private String signingKeyRef;
        private String platformCertificateRef;
        private String callbackPath;
        private String notifyUrl;
        private String queryPolicy;
        private String refundPolicy;
        private String settlementRuleVersion;
        private String approvedTestAmount;
        private String callbackSecretRef;
        private String signatureMode;
        private boolean enabled;

        public PaymentChannelProfile toProfile(String channelId) {
            return new PaymentChannelProfile(channelId, provider, product, environment, endpointRef, merchantRef,
                    signingKeyRef, platformCertificateRef, callbackPath, queryPolicy, refundPolicy,
                    settlementRuleVersion, approvedTestAmount, callbackSecretRef, signatureMode, enabled, notifyUrl);
        }

        public PaymentProvider getProvider() { return provider; }
        public void setProvider(PaymentProvider provider) { this.provider = provider; }
        public String getProduct() { return product; }
        public void setProduct(String product) { this.product = product; }
        public PaymentEnvironment getEnvironment() { return environment; }
        public void setEnvironment(PaymentEnvironment environment) { this.environment = environment; }
        public String getEndpointRef() { return endpointRef; }
        public void setEndpointRef(String endpointRef) { this.endpointRef = endpointRef; }
        public String getMerchantRef() { return merchantRef; }
        public void setMerchantRef(String merchantRef) { this.merchantRef = merchantRef; }
        public String getSigningKeyRef() { return signingKeyRef; }
        public void setSigningKeyRef(String signingKeyRef) { this.signingKeyRef = signingKeyRef; }
        public String getPlatformCertificateRef() { return platformCertificateRef; }
        public void setPlatformCertificateRef(String platformCertificateRef) { this.platformCertificateRef = platformCertificateRef; }
        public String getCallbackPath() { return callbackPath; }
        public void setCallbackPath(String callbackPath) { this.callbackPath = callbackPath; }
        public String getNotifyUrl() { return notifyUrl; }
        public void setNotifyUrl(String notifyUrl) { this.notifyUrl = notifyUrl; }
        public String getQueryPolicy() { return queryPolicy; }
        public void setQueryPolicy(String queryPolicy) { this.queryPolicy = queryPolicy; }
        public String getRefundPolicy() { return refundPolicy; }
        public void setRefundPolicy(String refundPolicy) { this.refundPolicy = refundPolicy; }
        public String getSettlementRuleVersion() { return settlementRuleVersion; }
        public void setSettlementRuleVersion(String settlementRuleVersion) { this.settlementRuleVersion = settlementRuleVersion; }
        public String getApprovedTestAmount() { return approvedTestAmount; }
        public void setApprovedTestAmount(String approvedTestAmount) { this.approvedTestAmount = approvedTestAmount; }
        public String getCallbackSecretRef() { return callbackSecretRef; }
        public void setCallbackSecretRef(String callbackSecretRef) { this.callbackSecretRef = callbackSecretRef; }
        public String getSignatureMode() { return signatureMode; }
        public void setSignatureMode(String signatureMode) { this.signatureMode = signatureMode; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class AlipayProperties {
        private String appId = "";
        private String privateKey = "";
        private String alipayPublicKey = "";
        private String sellerId = "";

        public String getAppId() { return appId; }
        public void setAppId(String appId) { this.appId = appId == null ? "" : appId; }
        public String getPrivateKey() { return privateKey; }
        public void setPrivateKey(String privateKey) { this.privateKey = privateKey == null ? "" : privateKey; }
        public String getAlipayPublicKey() { return alipayPublicKey; }
        public void setAlipayPublicKey(String alipayPublicKey) { this.alipayPublicKey = alipayPublicKey == null ? "" : alipayPublicKey; }
        public String getSellerId() { return sellerId; }
        public void setSellerId(String sellerId) { this.sellerId = sellerId == null ? "" : sellerId; }
    }

    public static class CallbackProperties {
        private boolean enabled;
        private int maxBodyBytes = 65536;
        private long timestampSkewSeconds = 300;
        private boolean testOnlyHmacEnabled;
        private Map<String, String> hmacSecrets = new LinkedHashMap<>();

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getMaxBodyBytes() { return maxBodyBytes; }
        public void setMaxBodyBytes(int maxBodyBytes) { this.maxBodyBytes = maxBodyBytes; }
        public long getTimestampSkewSeconds() { return timestampSkewSeconds; }
        public void setTimestampSkewSeconds(long timestampSkewSeconds) { this.timestampSkewSeconds = timestampSkewSeconds; }
        public boolean isTestOnlyHmacEnabled() { return testOnlyHmacEnabled; }
        public void setTestOnlyHmacEnabled(boolean testOnlyHmacEnabled) { this.testOnlyHmacEnabled = testOnlyHmacEnabled; }
        public Map<String, String> getHmacSecrets() { return hmacSecrets; }
        public void setHmacSecrets(Map<String, String> hmacSecrets) {
            this.hmacSecrets = hmacSecrets == null ? new LinkedHashMap<>() : hmacSecrets;
        }
    }
}
