package com.onecard.payment.mapper;

import com.onecard.payment.api.dto.PaymentEnvironment;
import com.onecard.payment.api.dto.PaymentProvider;
import com.onecard.payment.config.PaymentChannelProfile;
import com.onecard.payment.entity.PaymentChannelConfiguration;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentChannelConfigurationMapper {
    private static final String COLUMNS = "channel_id, provider, product, environment, endpoint_ref, merchant_ref, "
            + "signing_key_ref, platform_certificate_ref, callback_path, notify_url, query_policy, refund_policy, "
            + "settlement_rule_version, approved_test_amount, callback_secret_ref, signature_mode, enabled, revision, "
            + "created_by, updated_by, create_time, update_time";

    private final JdbcTemplate jdbc;

    public PaymentChannelConfigurationMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PaymentChannelConfiguration> list() {
        return jdbc.query("SELECT " + COLUMNS + " FROM payment_channel_configuration ORDER BY channel_id",
                PaymentChannelConfigurationMapper::map);
    }

    public PaymentChannelConfiguration find(String channelId) {
        List<PaymentChannelConfiguration> rows = jdbc.query("SELECT " + COLUMNS
                        + " FROM payment_channel_configuration WHERE channel_id = ?",
                PaymentChannelConfigurationMapper::map, channelId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public int insert(PaymentChannelProfile profile, String actor, Instant now) {
        return jdbc.update("INSERT INTO payment_channel_configuration (" + COLUMNS + ") "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)",
                parameters(profile, actor, actor, now, now));
    }

    public int update(PaymentChannelProfile profile, String actor, long expectedRevision, Instant now) {
        return jdbc.update("UPDATE payment_channel_configuration SET provider = ?, product = ?, environment = ?, "
                        + "endpoint_ref = ?, merchant_ref = ?, signing_key_ref = ?, platform_certificate_ref = ?, "
                        + "callback_path = ?, notify_url = ?, query_policy = ?, refund_policy = ?, "
                        + "settlement_rule_version = ?, approved_test_amount = ?, callback_secret_ref = ?, "
                        + "signature_mode = ?, enabled = ?, revision = revision + 1, updated_by = ?, update_time = ? "
                        + "WHERE channel_id = ? AND revision = ?",
                profile.provider().name(), profile.product(), profile.environment().name(), profile.endpointRef(),
                profile.merchantRef(), profile.signingKeyRef(), profile.platformCertificateRef(),
                profile.callbackPath(), profile.notifyUrl(), profile.queryPolicy(), profile.refundPolicy(),
                profile.settlementRuleVersion(), profile.approvedTestAmount(), profile.callbackSecretRef(),
                profile.signatureMode(), profile.enabled(), actor, Timestamp.from(now), profile.channelId(),
                expectedRevision);
    }

    private static Object[] parameters(PaymentChannelProfile profile, String createdBy, String updatedBy,
            Instant createdAt, Instant updatedAt) {
        return new Object[] {profile.channelId(), profile.provider().name(), profile.product(),
                profile.environment().name(), profile.endpointRef(), profile.merchantRef(), profile.signingKeyRef(),
                profile.platformCertificateRef(), profile.callbackPath(), profile.notifyUrl(), profile.queryPolicy(),
                profile.refundPolicy(), profile.settlementRuleVersion(), profile.approvedTestAmount(),
                profile.callbackSecretRef(), profile.signatureMode(), profile.enabled(), createdBy, updatedBy,
                Timestamp.from(createdAt), Timestamp.from(updatedAt)};
    }

    private static PaymentChannelConfiguration map(java.sql.ResultSet resultSet, int rowNum)
            throws java.sql.SQLException {
        Timestamp createdAt = resultSet.getTimestamp("create_time");
        Timestamp updatedAt = resultSet.getTimestamp("update_time");
        return new PaymentChannelConfiguration(resultSet.getString("channel_id"),
                PaymentProvider.valueOf(resultSet.getString("provider")), resultSet.getString("product"),
                PaymentEnvironment.valueOf(resultSet.getString("environment")), resultSet.getString("endpoint_ref"),
                resultSet.getString("merchant_ref"), resultSet.getString("signing_key_ref"),
                resultSet.getString("platform_certificate_ref"), resultSet.getString("callback_path"),
                resultSet.getString("notify_url"), resultSet.getString("query_policy"),
                resultSet.getString("refund_policy"), resultSet.getString("settlement_rule_version"),
                resultSet.getString("approved_test_amount"), resultSet.getString("callback_secret_ref"),
                resultSet.getString("signature_mode"), resultSet.getBoolean("enabled"),
                resultSet.getLong("revision"), resultSet.getString("created_by"),
                resultSet.getString("updated_by"), createdAt.toInstant(), updatedAt.toInstant());
    }
}
