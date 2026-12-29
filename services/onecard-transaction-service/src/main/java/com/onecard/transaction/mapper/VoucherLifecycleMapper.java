package com.onecard.transaction.mapper;

import com.onecard.transaction.entity.VoucherClaimRecord;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotQuery;
import com.onecard.transaction.api.dto.VoucherRedemptionSnapshotVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import com.onecard.transaction.vo.VoucherClaimPageVO;
import com.onecard.transaction.vo.VoucherClaimVO;
import com.onecard.transaction.vo.VoucherRedemptionPageVO;
import com.onecard.transaction.vo.VoucherRedemptionVO;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherLifecycleMapper {
    private final JdbcTemplate jdbc;

    public VoucherLifecycleMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<VoucherCampaignVO> claimableCampaigns(UUID accountId, String subjectSource, int limit, long offset) {
        return jdbc.query("SELECT c.campaign_id, c.name, c.voucher_type, c.value_amount, c.threshold_amount, "
                        + "c.audience, c.scene, c.claimed_count, c.quota, c.redeemed_count, c.expires_on, "
                        + "c.status, c.scope_type, c.scope_value FROM voucher_campaign c "
                        + "WHERE c.status = 'ACTIVE' AND c.expires_on >= ? AND c.claimed_count < c.quota "
                        + "AND (c.scope_type = 'ALL' OR c.scope_type = 'SUBJECT_SOURCE' AND c.scope_value = ? "
                        + "OR c.scope_type = 'ACCOUNT_IDS' AND EXISTS (SELECT 1 FROM voucher_campaign_account a "
                        + "WHERE a.campaign_id = c.campaign_id AND a.account_id = ?)) "
                        + "AND NOT EXISTS (SELECT 1 FROM voucher_claim vc WHERE vc.campaign_id = c.campaign_id "
                        + "AND vc.account_id = ?) ORDER BY c.create_time DESC, c.campaign_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> campaign(rs.getString("campaign_id"), rs.getString("name"),
                        rs.getString("voucher_type"), rs.getBigDecimal("value_amount"),
                        rs.getBigDecimal("threshold_amount"), rs.getString("audience"), rs.getString("scene"),
                        rs.getInt("claimed_count"), rs.getInt("quota"), rs.getInt("redeemed_count"),
                        rs.getDate("expires_on").toLocalDate(), rs.getString("status"),
                        rs.getString("scope_type"), rs.getString("scope_value")),
                java.sql.Date.valueOf(LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))), subjectSource,
                accountId.toString(), accountId.toString(), limit, offset);
    }

    public long claimableCampaignCount(UUID accountId, String subjectSource) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_campaign c "
                        + "WHERE c.status = 'ACTIVE' AND c.expires_on >= ? AND c.claimed_count < c.quota "
                        + "AND (c.scope_type = 'ALL' OR c.scope_type = 'SUBJECT_SOURCE' AND c.scope_value = ? "
                        + "OR c.scope_type = 'ACCOUNT_IDS' AND EXISTS (SELECT 1 FROM voucher_campaign_account a "
                        + "WHERE a.campaign_id = c.campaign_id AND a.account_id = ?)) "
                        + "AND NOT EXISTS (SELECT 1 FROM voucher_claim vc WHERE vc.campaign_id = c.campaign_id "
                        + "AND vc.account_id = ?)", Long.class,
                java.sql.Date.valueOf(LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"))), subjectSource,
                accountId.toString(), accountId.toString());
        return count == null ? 0 : count;
    }

    public CampaignClaimData campaignForUpdate(String campaignId) {
        jdbc.query("SELECT campaign_id FROM voucher_campaign WHERE campaign_id = ? FOR UPDATE", rs -> null, campaignId);
        return jdbc.query("SELECT campaign_id, name, voucher_type, value_amount, threshold_amount, scene, expires_on, "
                        + "status, scope_type, scope_value, claimed_count, quota FROM voucher_campaign WHERE campaign_id = ?",
                (rs, row) -> new CampaignClaimData(rs.getString("campaign_id"), rs.getString("name"),
                        rs.getString("voucher_type"), rs.getBigDecimal("value_amount"),
                        rs.getBigDecimal("threshold_amount"), rs.getString("scene"),
                        rs.getDate("expires_on").toLocalDate(), rs.getString("status"), rs.getString("scope_type"),
                        rs.getString("scope_value"), rs.getInt("claimed_count"), rs.getInt("quota")), campaignId)
                .stream().findFirst().orElse(null);
    }

    public boolean targetAccountAllowed(String campaignId, UUID accountId) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_campaign_account "
                + "WHERE campaign_id = ? AND account_id = ?", Integer.class, campaignId, accountId.toString());
        return count != null && count > 0;
    }

    public VoucherClaimRecord claimByOperation(UUID operationId) {
        return claimRecord("WHERE vc.claim_operation_id = ?", operationId.toString());
    }

    public VoucherClaimRecord claimByCampaignAccountForUpdate(String campaignId, UUID accountId) {
        jdbc.query("SELECT claim_id FROM voucher_claim WHERE campaign_id = ? AND account_id = ? FOR UPDATE",
                rs -> null, campaignId, accountId.toString());
        return claimRecord("WHERE vc.campaign_id = ? AND vc.account_id = ?", campaignId, accountId.toString());
    }

    public VoucherClaimRecord claimByIdForUpdate(UUID claimId) {
        jdbc.query("SELECT claim_id FROM voucher_claim WHERE claim_id = ? FOR UPDATE", rs -> null, claimId.toString());
        return claimRecord("WHERE vc.claim_id = ?", claimId.toString());
    }

    public void claim(UUID claimId, UUID operationId, CampaignClaimData campaign, UUID accountId,
            BigDecimal remainingAmount, int remainingUses) {
        jdbc.update("INSERT INTO voucher_claim (claim_id, campaign_id, account_id, claim_operation_id, "
                        + "remaining_amount, remaining_uses, status) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE')",
                claimId.toString(), campaign.campaignId(), accountId.toString(), operationId.toString(),
                remainingAmount, remainingUses);
        jdbc.update("UPDATE voucher_campaign SET claimed_count = claimed_count + 1, "
                        + "update_time = CURRENT_TIMESTAMP(6) WHERE campaign_id = ? AND status = 'ACTIVE' "
                        + "AND claimed_count < quota", campaign.campaignId());
    }

    public VoucherClaimPageVO claims(UUID accountId, int page, int size) {
        List<VoucherClaimVO> items = jdbc.query("SELECT vc.claim_id, vc.campaign_id, c.name, c.voucher_type, "
                        + "c.value_amount, c.threshold_amount, c.scene, vc.remaining_amount, vc.remaining_uses, "
                        + "c.expires_on, vc.status, vc.create_time FROM voucher_claim vc "
                        + "JOIN voucher_campaign c ON c.campaign_id = vc.campaign_id WHERE vc.account_id = ? "
                        + "ORDER BY vc.create_time DESC, vc.claim_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> claimVO(rs.getString("claim_id"), rs.getString("campaign_id"), rs.getString("name"),
                        rs.getString("voucher_type"), rs.getBigDecimal("value_amount"),
                        rs.getBigDecimal("threshold_amount"), rs.getString("scene"),
                        rs.getBigDecimal("remaining_amount"), rs.getInt("remaining_uses"),
                        rs.getDate("expires_on").toLocalDate(), rs.getString("status"),
                        rs.getTimestamp("create_time").toInstant()),
                accountId.toString(), size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_claim WHERE account_id = ?", Long.class,
                accountId.toString());
        return new VoucherClaimPageVO(items, page, size, total == null ? 0 : total);
    }

    public VoucherRedemptionVO redemptionByOperation(String operationId) {
        return redemption("WHERE operation_id = ?", operationId);
    }

    public VoucherRedemptionVO redemptionByOperationForUpdate(String operationId) {
        jdbc.query("SELECT redemption_id FROM voucher_redemption WHERE operation_id = ? FOR UPDATE", rs -> null,
                operationId);
        return redemptionByOperation(operationId);
    }

    public VoucherRedemptionPageVO redemptions(int page, int size) {
        List<VoucherRedemptionVO> items = jdbc.query("SELECT r.redemption_id, r.operation_id, r.claim_id, "
                        + "r.campaign_id, c.name AS campaign_name, r.account_id, r.tenant_id, r.terminal_id, "
                        + "r.purchase_amount, r.voucher_amount, r.account_amount, r.currency, r.status, r.redeemed_at "
                        + "FROM voucher_redemption r JOIN voucher_campaign c ON c.campaign_id = r.campaign_id "
                        + "WHERE r.status = 'REDEEMED' ORDER BY r.redeemed_at DESC, r.redemption_id DESC LIMIT ? OFFSET ?",
                VoucherLifecycleMapper::mapRedemption, size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_redemption WHERE status = 'REDEEMED'", Long.class);
        return new VoucherRedemptionPageVO(items, page, size, total == null ? 0 : total);
    }

    public VoucherRedemptionPageVO redemptions(UUID accountId, int page, int size) {
        List<VoucherRedemptionVO> items = jdbc.query("SELECT r.redemption_id, r.operation_id, r.claim_id, "
                        + "r.campaign_id, c.name AS campaign_name, r.account_id, r.tenant_id, r.terminal_id, "
                        + "r.purchase_amount, r.voucher_amount, r.account_amount, r.currency, r.status, r.redeemed_at "
                        + "FROM voucher_redemption r JOIN voucher_campaign c ON c.campaign_id = r.campaign_id "
                        + "WHERE r.account_id = ? AND r.status = 'REDEEMED' "
                        + "ORDER BY r.redeemed_at DESC, r.redemption_id DESC LIMIT ? OFFSET ?",
                VoucherLifecycleMapper::mapRedemption, accountId.toString(), size, (long) page * size);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_redemption "
                + "WHERE account_id = ? AND status = 'REDEEMED'", Long.class, accountId.toString());
        return new VoucherRedemptionPageVO(items, page, size, total == null ? 0 : total);
    }

    public List<VoucherRedemptionSnapshotVO> redemptionSnapshots(VoucherRedemptionSnapshotQuery query,
            int limit, Instant snapshotAt) {
        boolean hasCursor = query.afterRedeemedAt() != null;
        String cursor = hasCursor ? " AND (r.redeemed_at > ? OR (r.redeemed_at = ? AND r.redemption_id > ?)) " : " ";
        String sql = "SELECT r.redemption_id, r.operation_id, r.claim_id, r.campaign_id, c.name AS campaign_name, "
                + "r.account_id, r.tenant_id, r.terminal_id, r.purchase_amount, r.voucher_amount, r.account_amount, "
                + "r.currency, r.device_occurred_at, r.redeemed_at FROM voucher_redemption r "
                + "JOIN voucher_campaign c ON c.campaign_id = r.campaign_id "
                + "WHERE r.status = 'REDEEMED' AND r.device_occurred_at >= ? AND r.device_occurred_at < ? "
                + "AND r.redeemed_at <= ? AND r.create_time <= ?" + cursor
                + "ORDER BY r.redeemed_at, r.redemption_id LIMIT ?";
        java.util.List<Object> parameters = new java.util.ArrayList<>();
        parameters.add(Timestamp.from(query.from()));
        parameters.add(Timestamp.from(query.to()));
        parameters.add(Timestamp.from(snapshotAt));
        parameters.add(Timestamp.from(snapshotAt));
        if (hasCursor) {
            parameters.add(Timestamp.from(query.afterRedeemedAt()));
            parameters.add(Timestamp.from(query.afterRedeemedAt()));
            parameters.add(query.afterRedemptionId().toString());
        }
        parameters.add(limit);
        return jdbc.query(sql, (rs, row) -> new VoucherRedemptionSnapshotVO(
                UUID.fromString(rs.getString("redemption_id")), rs.getString("operation_id"),
                UUID.fromString(rs.getString("claim_id")), rs.getString("campaign_id"),
                rs.getString("campaign_name"), UUID.fromString(rs.getString("account_id")),
                rs.getString("tenant_id"), rs.getString("terminal_id"), amount(rs.getBigDecimal("purchase_amount")),
                amount(rs.getBigDecimal("voucher_amount")), amount(rs.getBigDecimal("account_amount")),
                rs.getString("currency"), rs.getTimestamp("device_occurred_at").toInstant(),
                rs.getTimestamp("redeemed_at").toInstant()), parameters.toArray());
    }

    public void insertRedemption(UUID redemptionId, String operationId, VoucherClaimRecord claim,
            String tenantId, String terminalId, java.time.Instant occurredAt, BigDecimal purchaseAmount, BigDecimal voucherAmount,
            BigDecimal accountAmount) {
        jdbc.update("INSERT INTO voucher_redemption (redemption_id, operation_id, claim_id, campaign_id, account_id, "
                        + "tenant_id, terminal_id, device_occurred_at, purchase_amount, voucher_amount, account_amount, currency, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'CNY', 'PROCESSING')",
                redemptionId.toString(), operationId, claim.claimId().toString(), claim.campaignId(),
                claim.accountId().toString(), tenantId, terminalId, Timestamp.from(occurredAt), purchaseAmount,
                voucherAmount, accountAmount);
    }

    public void updateClaimUsage(UUID claimId, BigDecimal remainingAmount, int remainingUses) {
        String status = remainingAmount.signum() == 0 && remainingUses == 0 ? "EXHAUSTED" : "ACTIVE";
        jdbc.update("UPDATE voucher_claim SET remaining_amount = ?, remaining_uses = ?, status = ?, "
                        + "update_time = CURRENT_TIMESTAMP(6) WHERE claim_id = ?",
                remainingAmount, remainingUses, status, claimId.toString());
    }

    public void completeRedemption(String operationId) {
        List<String> campaignIds = jdbc.query("SELECT campaign_id FROM voucher_redemption WHERE operation_id = ? "
                        + "AND status = 'PROCESSING'", (rs, row) -> rs.getString("campaign_id"), operationId);
        if (campaignIds.isEmpty()) return;
        int updated = jdbc.update("UPDATE voucher_redemption SET status = 'REDEEMED', "
                        + "redeemed_at = CURRENT_TIMESTAMP(6), update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE operation_id = ? AND status = 'PROCESSING'", operationId);
        if (updated == 1) {
            jdbc.update("UPDATE voucher_campaign SET redeemed_count = redeemed_count + 1, "
                    + "update_time = CURRENT_TIMESTAMP(6) WHERE campaign_id = ?", campaignIds.getFirst());
        }
    }

    public void markRedemptionReleased(String operationId) {
        jdbc.update("UPDATE voucher_redemption SET status = 'RELEASED', update_time = CURRENT_TIMESTAMP(6) "
                + "WHERE operation_id = ? AND status = 'PROCESSING'", operationId);
    }

    private VoucherClaimRecord claimRecord(String where, Object... args) {
        List<VoucherClaimRecord> rows = jdbc.query("SELECT vc.claim_id, vc.campaign_id, vc.account_id, c.name, "
                        + "c.voucher_type, c.value_amount, c.threshold_amount, c.scene, vc.remaining_amount, "
                        + "vc.remaining_uses, vc.status AS claim_status, c.status AS campaign_status, c.expires_on, "
                        + "vc.create_time FROM voucher_claim vc JOIN voucher_campaign c ON c.campaign_id = vc.campaign_id "
                        + where,
                (rs, row) -> new VoucherClaimRecord(UUID.fromString(rs.getString("claim_id")),
                        rs.getString("campaign_id"), UUID.fromString(rs.getString("account_id")),
                        rs.getString("name"), rs.getString("voucher_type"), rs.getBigDecimal("value_amount"),
                        rs.getBigDecimal("threshold_amount"), rs.getString("scene"),
                        rs.getBigDecimal("remaining_amount"), rs.getInt("remaining_uses"),
                        rs.getString("claim_status"), rs.getString("campaign_status"),
                        rs.getDate("expires_on").toLocalDate(), rs.getTimestamp("create_time").toInstant()), args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private VoucherRedemptionVO redemption(String where, Object... args) {
        List<VoucherRedemptionVO> rows = jdbc.query("SELECT r.redemption_id, r.operation_id, r.claim_id, "
                        + "r.campaign_id, c.name AS campaign_name, r.account_id, r.tenant_id, r.terminal_id, "
                        + "r.purchase_amount, r.voucher_amount, r.account_amount, r.currency, r.status, r.redeemed_at "
                        + "FROM voucher_redemption r JOIN voucher_campaign c ON c.campaign_id = r.campaign_id "
                        + where.replace("operation_id", "r.operation_id"),
                VoucherLifecycleMapper::mapRedemption, args);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static VoucherRedemptionVO mapRedemption(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        Timestamp redeemedAt = rs.getTimestamp("redeemed_at");
        return new VoucherRedemptionVO(UUID.fromString(rs.getString("redemption_id")),
                rs.getString("operation_id"), UUID.fromString(rs.getString("claim_id")),
                rs.getString("campaign_id"), rs.getString("campaign_name"),
                UUID.fromString(rs.getString("account_id")), rs.getString("tenant_id"), rs.getString("terminal_id"),
                amount(rs.getBigDecimal("purchase_amount")), amount(rs.getBigDecimal("voucher_amount")),
                amount(rs.getBigDecimal("account_amount")), rs.getString("currency"), rs.getString("status"),
                redeemedAt == null ? null : redeemedAt.toInstant());
    }

    private static VoucherCampaignVO campaign(String id, String name, String type, BigDecimal value,
            BigDecimal threshold, String audience, String scene, int claimed, int quota, int redeemed,
            LocalDate expires, String status, String scopeType, String scopeValue) {
        String faceValue = "满减券".equals(type) ? "满 ¥" + amount(threshold) + " 减 ¥" + amount(value)
                : "次卡券".equals(type) ? amount(value) + " 次" : "¥" + amount(value);
        return new VoucherCampaignVO(id, name, type, faceValue, audience, scene, claimed, quota, redeemed,
                expires.toString(), status, scopeType, scopeValue == null ? "" : scopeValue);
    }

    private static VoucherClaimVO claimVO(String claimId, String campaignId, String name, String type,
            BigDecimal value, BigDecimal threshold, String scene, BigDecimal remainingAmount, int remainingUses,
            LocalDate expires, String status, java.time.Instant claimedAt) {
        String faceValue = "满减券".equals(type) ? "满 ¥" + amount(threshold) + " 减 ¥" + amount(value)
                : "次卡券".equals(type) ? amount(value) + " 次" : "¥" + amount(value);
        return new VoucherClaimVO(UUID.fromString(claimId), campaignId, name, type, faceValue, scene,
                amount(remainingAmount), remainingUses, expires.toString(), status, claimedAt);
    }

    private static String amount(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2).toPlainString();
    }

    public record CampaignClaimData(String campaignId, String name, String type, BigDecimal value,
            BigDecimal threshold, String scene, LocalDate expiresOn, String status, String scopeType,
            String scopeValue, int claimedCount, int quota) {
    }

}
