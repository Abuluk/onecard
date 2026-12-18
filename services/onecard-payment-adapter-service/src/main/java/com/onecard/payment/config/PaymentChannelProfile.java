package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import java.math.BigDecimal;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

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
        boolean enabled,
        String notifyUrl) {

    public PaymentChannelProfile(String channelId, PaymentProvider provider, String product,
            PaymentEnvironment environment, String endpointRef, String merchantRef, String signingKeyRef,
            String platformCertificateRef, String callbackPath, String queryPolicy, String refundPolicy,
            String settlementRuleVersion, String approvedTestAmount, String callbackSecretRef,
            String signatureMode, boolean enabled) {
        this(channelId, provider, product, environment, endpointRef, merchantRef, signingKeyRef,
                platformCertificateRef, callbackPath, queryPolicy, refundPolicy, settlementRuleVersion,
                approvedTestAmount, callbackSecretRef, signatureMode, enabled, null);
    }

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
        require(notifyUrl, "notifyUrl");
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
        URI callback;
        try {
            callback = URI.create(notifyUrl);
        } catch (IllegalArgumentException invalidCallback) {
            throw new IllegalArgumentException("notifyUrl must be a publicly reachable HTTPS callback URL for " + channelId);
        }
        if (!"https".equalsIgnoreCase(callback.getScheme()) || callback.getHost() == null
                || callback.getUserInfo() != null || callback.getQuery() != null || callback.getFragment() != null
                || !callbackPath.equals(callback.getRawPath()) || isLocalHost(callback.getHost())) {
            throw new IllegalArgumentException("notifyUrl must be a publicly reachable HTTPS callback URL for " + channelId);
        }
    }

    public PaymentChannelProfile withEnabled(boolean value) {
        return new PaymentChannelProfile(channelId, provider, product, environment, endpointRef, merchantRef,
                signingKeyRef, platformCertificateRef, callbackPath, queryPolicy, refundPolicy,
                settlementRuleVersion, approvedTestAmount, callbackSecretRef, signatureMode, value, notifyUrl);
    }

    private static void require(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required for enabled channel");
    }

    private static boolean isLocalHost(String host) {
        String value = host.toLowerCase();
        return value.equals("localhost") || value.endsWith(".localhost") || value.endsWith(".local")
                || value.endsWith(".internal") || value.endsWith(".lan") || isNonPublicIp(value);
    }

    private static boolean isNonPublicIp(String host) {
        if (!host.contains(":") && !host.matches("[0-9.]+")) return false;
        try {
            InetAddress address = InetAddress.getByName(host);
            if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress() || address.isMulticastAddress()) return true;
            if (address instanceof Inet6Address) {
                int first = Byte.toUnsignedInt(address.getAddress()[0]);
                return (first & 0xfe) == 0xfc;
            }
            String[] octets = host.split("\\.");
            if (octets.length != 4) return true;
            int first = Integer.parseInt(octets[0]);
            int second = Integer.parseInt(octets[1]);
            return first == 0 || first == 100 && second >= 64 && second <= 127;
        } catch (UnknownHostException | NumberFormatException invalidAddress) {
            return true;
        }
    }
}
