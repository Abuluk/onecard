package com.onecard.payment.config;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentChannelPropertiesTest {
    @Test
    void keepsIncompleteChannelsDisabledAndValidatesAnyEnabledChannel() {
        PaymentChannelProperties properties = new PaymentChannelProperties();
        properties.getAlipay().setAppId("sandbox-app");
        properties.getAlipay().setPrivateKey("private-key");
        properties.getAlipay().setAlipayPublicKey("public-key");
        properties.getAlipay().setSellerId("sandbox-seller");
        PaymentChannelProperties.ChannelProfileProperties disabled = new PaymentChannelProperties.ChannelProfileProperties();
        disabled.setProvider(PaymentProvider.ALIPAY);
        disabled.setProduct("ALIPAY_PRODUCT_PENDING");
        disabled.setEnvironment(PaymentEnvironment.SANDBOX);
        properties.getChannels().put("ALIPAY_DEV", disabled);

        assertThat(properties.profiles().get("ALIPAY_DEV").enabled()).isFalse();
        disabled.setProduct("ALIPAY_TEST_PRODUCT");
        disabled.setEnabled(true);

        assertThatThrownBy(properties::profiles).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("endpointRef");
    }

    @Test
    void acceptsOnlyFullPublicHttpsCallbackUrlsMatchingTheConfiguredPath() {
        PaymentChannelProperties properties = new PaymentChannelProperties();
        configureAlipay(properties);
        properties.getChannels().put("ALIPAY_DEV", enabledAlipayProfile(
                "https://tunnel.example.net/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks"));

        assertThat(properties.profiles().get("ALIPAY_DEV").notifyUrl())
                .isEqualTo("https://tunnel.example.net/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks");

        PaymentChannelProperties local = new PaymentChannelProperties();
        configureAlipay(local);
        local.getChannels().put("ALIPAY_DEV", enabledAlipayProfile(
                "https://localhost/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks"));
        assertThatThrownBy(local::profiles).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("notifyUrl");

        PaymentChannelProperties privateAddress = new PaymentChannelProperties();
        configureAlipay(privateAddress);
        privateAddress.getChannels().put("ALIPAY_DEV", enabledAlipayProfile(
                "https://192.168.1.10/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks"));
        assertThatThrownBy(privateAddress::profiles).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("notifyUrl");

        PaymentChannelProperties mismatchedPath = new PaymentChannelProperties();
        configureAlipay(mismatchedPath);
        mismatchedPath.getChannels().put("ALIPAY_DEV", enabledAlipayProfile("https://tunnel.example.net/wrong"));
        assertThatThrownBy(mismatchedPath::profiles).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("notifyUrl");
    }

    private static PaymentChannelProperties.ChannelProfileProperties enabledAlipayProfile(String notifyUrl) {
        PaymentChannelProperties.ChannelProfileProperties profile = new PaymentChannelProperties.ChannelProfileProperties();
        profile.setProvider(PaymentProvider.ALIPAY);
        profile.setProduct("ALIPAY_BARCODE");
        profile.setEnvironment(PaymentEnvironment.SANDBOX);
        profile.setEndpointRef("https://openapi-sandbox.dl.alipaydev.com/gateway.do");
        profile.setMerchantRef("sandbox-seller");
        profile.setSigningKeyRef("env:ALIPAY_APP_PRIVATE_KEY");
        profile.setPlatformCertificateRef("env:ALIPAY_PUBLIC_KEY");
        profile.setCallbackPath("/api/payment-adapter/channel/v1/ALIPAY_DEV/callbacks");
        profile.setNotifyUrl(notifyUrl);
        profile.setQueryPolicy("QUERY_BY_ORDER_NO");
        profile.setRefundPolicy("REFUND_BY_REQUEST_NO");
        profile.setSettlementRuleVersion("alipay-sandbox-v1");
        profile.setApprovedTestAmount("0.01");
        profile.setCallbackSecretRef("env:ALIPAY_PUBLIC_KEY");
        profile.setSignatureMode("PROVIDER");
        profile.setEnabled(true);
        return profile;
    }

    private static void configureAlipay(PaymentChannelProperties properties) {
        properties.getAlipay().setAppId("sandbox-app");
        properties.getAlipay().setPrivateKey("private-key");
        properties.getAlipay().setAlipayPublicKey("public-key");
        properties.getAlipay().setSellerId("sandbox-seller");
    }
}
