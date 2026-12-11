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
}
