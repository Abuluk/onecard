package com.onecard.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.dto.PaymentChannelConfigurationDTO;
import com.onecard.payment.mapper.PaymentChannelConfigurationMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "onecard.payment.api.enabled=false",
        "onecard.payment.db.enabled=true",
        "PAYMENT_ADAPTER_DB_ENABLED=true",
        "spring.datasource.url=jdbc:h2:mem:payment_channel_configuration_it;MODE=MySQL;DB_CLOSE_DELAY=-1"
})
@ActiveProfiles("test")
class PaymentChannelConfigurationPersistenceIntegrationTest {
    @Autowired
    private PaymentChannelConfigurationMapper mapper;

    @Autowired
    private PaymentChannelConfigurationService service;

    @Test
    void persistsChannelUpdatesWithRevisionAndStableCreateRetry() {
        String channelId = "CHANNEL_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        PaymentChannelConfigurationDTO create = request("https://merchant.example.test/gateway.do", null);

        var created = service.save(channelId, create, "admin-1");
        assertThat(created.revision()).isEqualTo(1);
        assertThat(created.createdBy()).isEqualTo("admin-1");
        assertThat(created.updatedBy()).isEqualTo("admin-1");

        PaymentChannelConfigurationDTO update = request("https://merchant.example.test/v2/gateway.do", 1L);
        var updated = service.save(channelId, update, "admin-2");
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(updated.createdBy()).isEqualTo("admin-1");
        assertThat(updated.updatedBy()).isEqualTo("admin-2");
        assertThat(updated.endpointRef()).isEqualTo("https://merchant.example.test/v2/gateway.do");

        var replayed = service.save(channelId, update, "admin-3");
        assertThat(replayed.revision()).isEqualTo(2);
        assertThat(replayed.updatedBy()).isEqualTo("admin-2");
        assertThat(mapper.find(channelId).revision()).isEqualTo(2);
    }

    private static PaymentChannelConfigurationDTO request(String endpointRef, Long revision) {
        return new PaymentChannelConfigurationDTO(PaymentProvider.ALIPAY, "ALIPAY_PRECREATE",
                PaymentEnvironment.SANDBOX, endpointRef, "merchant-sandbox",
                "https://callbacks.example.test/api/payment-adapter/channel/v1/CALLBACK/callbacks",
                "REFUND_BY_REQUEST_NO", "sandbox-settlement-v1", "0.01", false, revision);
    }
}
