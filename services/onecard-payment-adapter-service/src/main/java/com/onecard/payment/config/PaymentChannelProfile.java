package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import java.math.BigDecimal;
import java.net.URI;

public record PaymentChannelProfile(
        String channelId,
        PaymentProvider provider,
        String product,
        PaymentEnvironment environment,
        String endpointRef,
        String merchantRef,
        String signingKeyRef,
        String platformCertificateRef,
        String callbackPath,
        String queryPolicy,
        String refundPolicy,
        String settlementRuleVersion,
        String approvedTestAmount,
        String callbackSecretRef,
        String signatureMode,
        boolean enabled) {

    public void validate() {
        if (channelId == null || channelId.isBlank()) throw new IllegalArgumentException("channelId is required");
        if (provider == null) throw new IllegalArgumentException("provider is required for " + channelId);
        if (product == null || product.isBlank()) throw new IllegalArgumentException("product is required for " + channelId);
        if (environment == null) throw new IllegalArgumentException("environment is required for " + channelId);
        if (!enabled) return;
        if (product.toUpperCase().contains("PENDING")) throw new IllegalArgumentException("product selection is pending for " + channelId);
        require(endpointRef, "endpointRef");
        require(merchantRef, "merchantRef");
        require(signingKeyRef, "signingKeyRef");
        require(platformCertificateRef, "platformCertificateRef");
        require(callbackPath, "callbackPath");
        require(signatureMode, "signatureMode");
        require(queryPolicy, "queryPolicy");
        require(refundPolicy, "refundPolicy");
        require(settlementRuleVersion, "settlementRuleVersion");
        require(approvedTestAmount, "approvedTestAmount");
        URI endpoint;
        try {
            endpoint = URI.create(endpointRef);
        } catch (IllegalArgumentException invalidEndpoint) {
            throw new IllegalArgumentException("endpointRef must be an HTTPS provider endpoint for " + channelId);
        }
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null) {
            throw new IllegalArgumentException("endpointRef must be an HTTPS provider endpoint for " + channelId);
        }
        String amount = approvedTestAmount;
        try {
            if (new BigDecimal(amount).signum() <= 0) throw new NumberFormatException();
        } catch (NumberFormatException invalidAmount) {
            throw new IllegalArgumentException("approvedTestAmount must be positive for " + channelId);
        }
        if (endpoint.getHost().toLowerCase().contains("prod")) {
            throw new IllegalArgumentException("enabled development channel cannot use a production endpoint: " + channelId);
        }
    }

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required for enabled channel");
    }
}
