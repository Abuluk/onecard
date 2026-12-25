package com.onecard.transaction.mapper;

import com.onecard.transaction.dto.CreateVoucherCampaignDTO;
import com.onecard.transaction.dto.DecideVoucherApprovalDTO;
import com.onecard.transaction.dto.UpdateVoucherCampaignStatusDTO;
import com.onecard.transaction.vo.VoucherApprovalVO;
import com.onecard.transaction.vo.VoucherCampaignVO;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class VoucherManagementMapper {
    private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final JdbcTemplate jdbc;

    public VoucherManagementMapper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public VoucherCampaignVO create(CreateVoucherCampaignDTO request, String actor) {
        String campaignId = "VCH-" + UUID.randomUUID();
        String status = hasApprovalDepartment(request) ? "PENDING" : "DRAFT";
        jdbc.update("INSERT INTO voucher_campaign "
                        + "(campaign_id, operation_id, name, voucher_type, value_amount, threshold_amount, audience, scene, "
                        + "quota, expires_on, approval_department, status, created_by, updated_by) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE operation_id = operation_id",
                campaignId, request.operationId().toString(), request.name().trim(), request.type(), request.value(),
                request.threshold(), request.audience().trim(), request.scene().trim(), request.quantity(),
                request.validUntil(), blankToNull(request.approvalDepartment()), status, actor, actor);
        VoucherCampaignVO campaign = findByOperation(request.operationId());
        if (hasApprovalDepartment(request) && matches(campaign.id(), request)) {
            String approvalId = "AP-" + UUID.randomUUID();
            jdbc.update("INSERT INTO voucher_approval_request "
                            + "(approval_id, campaign_id, department, applicant, request_type, quantity, budget_amount, status) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING') ON DUPLICATE KEY UPDATE campaign_id = campaign_id",
                    approvalId, campaign.id(), request.approvalDepartment().trim(), actor,
                    request.type() + " · " + campaign.faceValue(), request.quantity(),
                    request.value().multiply(BigDecimal.valueOf(request.quantity())));
        }
        return campaign;
    }

    public boolean matches(String campaignId, CreateVoucherCampaignDTO request) {
        return jdbc.query("SELECT name, voucher_type, value_amount, threshold_amount, audience, scene, quota, expires_on, "
                        + "approval_department FROM voucher_campaign WHERE campaign_id = ?",
                rs -> rs.next()
                        && request.name().trim().equals(rs.getString("name"))
                        && request.type().equals(rs.getString("voucher_type"))
                        && request.value().compareTo(rs.getBigDecimal("value_amount")) == 0
                        && equal(request.threshold(), rs.getBigDecimal("threshold_amount"))
                        && request.audience().trim().equals(rs.getString("audience"))
                        && request.scene().trim().equals(rs.getString("scene"))
                        && request.quantity() == rs.getInt("quota")
                        && request.validUntil().equals(rs.getDate("expires_on").toLocalDate())
                        && equal(blankToNull(request.approvalDepartment()), rs.getString("approval_department")),
                campaignId);
    }

    public VoucherCampaignVO findByOperation(UUID operationId) {
        return jdbc.queryForObject("SELECT campaign_id, name, voucher_type, value_amount, threshold_amount, audience, scene, "
                        + "claimed_count, quota, redeemed_count, expires_on, status FROM voucher_campaign WHERE operation_id = ?",
                (rs, row) -> campaign(rs.getString("campaign_id"), rs.getString("name"), rs.getString("voucher_type"),
                        rs.getBigDecimal("value_amount"), rs.getBigDecimal("threshold_amount"), rs.getString("audience"),
                        rs.getString("scene"), rs.getInt("claimed_count"), rs.getInt("quota"), rs.getInt("redeemed_count"),
                        rs.getDate("expires_on").toLocalDate().toString(), rs.getString("status")), operationId.toString());
    }

    public List<VoucherCampaignVO> campaigns(int page, int size, String search, String status) {
        String filter = " WHERE (? = '' OR campaign_id LIKE ? OR name LIKE ? OR audience LIKE ? OR scene LIKE ?) "
                + "AND (? = '' OR status = ?)";
        String term = search == null ? "" : search.trim();
        String like = "%" + term + "%";
        return jdbc.query("SELECT campaign_id, name, voucher_type, value_amount, threshold_amount, audience, scene, "
                        + "claimed_count, quota, redeemed_count, expires_on, status FROM voucher_campaign" + filter
                        + " ORDER BY create_time DESC, campaign_id DESC LIMIT ? OFFSET ?",
                (rs, row) -> campaign(rs.getString("campaign_id"), rs.getString("name"), rs.getString("voucher_type"),
                        rs.getBigDecimal("value_amount"), rs.getBigDecimal("threshold_amount"), rs.getString("audience"),
                        rs.getString("scene"), rs.getInt("claimed_count"), rs.getInt("quota"), rs.getInt("redeemed_count"),
                        rs.getDate("expires_on").toLocalDate().toString(), rs.getString("status")),
                term, like, like, like, like, status == null ? "" : status, status == null ? "" : status, size, page * size);
    }

    public long campaignCount(String search, String status) {
        String term = search == null ? "" : search.trim();
        String like = "%" + term + "%";
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_campaign "
                        + "WHERE (? = '' OR campaign_id LIKE ? OR name LIKE ? OR audience LIKE ? OR scene LIKE ?) "
                        + "AND (? = '' OR status = ?)", Long.class,
                term, like, like, like, like, status == null ? "" : status, status == null ? "" : status);
        return count == null ? 0 : count;
    }

    public List<VoucherApprovalVO> approvals(int page, int size) {
        return jdbc.query("SELECT a.approval_id, a.department, a.applicant, c.name, a.request_type, a.quantity, "
                        + "a.budget_amount, a.create_time, a.status FROM voucher_approval_request a "
                        + "JOIN voucher_campaign c ON c.campaign_id = a.campaign_id ORDER BY a.create_time DESC, a.approval_id DESC "
                        + "LIMIT ? OFFSET ?",
                (rs, row) -> new VoucherApprovalVO(rs.getString("approval_id"), rs.getString("department"),
                        rs.getString("applicant"), rs.getString("name"), rs.getString("request_type"),
                        rs.getInt("quantity"), "¥ " + rs.getBigDecimal("budget_amount").toPlainString(),
                        rs.getTimestamp("create_time").toLocalDateTime().format(DISPLAY_TIME), statusLabel(rs.getString("status"))),
                size, page * size);
    }

    public long approvalCount() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM voucher_approval_request", Long.class);
        return count == null ? 0 : count;
    }

    public String campaignIdForApproval(String approvalId) {
        return jdbc.query("SELECT campaign_id FROM voucher_approval_request WHERE approval_id = ?",
                rs -> rs.next() ? rs.getString("campaign_id") : null, approvalId);
    }

    public String approvalStatus(String approvalId) {
        return jdbc.query("SELECT status FROM voucher_approval_request WHERE approval_id = ?",
                rs -> rs.next() ? rs.getString("status") : null, approvalId);
    }

    public void decide(String approvalId, DecideVoucherApprovalDTO request, String actor) {
        String status = request.approved() ? "APPROVED" : "RETURNED";
        jdbc.update("UPDATE voucher_approval_request SET status = ?, decision_operation_id = ?, decided_by = ?, update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE approval_id = ? AND status = 'PENDING'",
                status, request.operationId().toString(), actor, approvalId);
        jdbc.update("UPDATE voucher_campaign SET status = ?, updated_by = ?, update_time = CURRENT_TIMESTAMP(6) "
                        + "WHERE campaign_id = (SELECT campaign_id FROM voucher_approval_request WHERE approval_id = ?) "
                        + "AND status = 'PENDING'",
                request.approved() ? "ACTIVE" : "PAUSED", actor, approvalId);
    }

    public String approvalIdForDecisionOperation(UUID operationId) {
        return jdbc.query("SELECT approval_id FROM voucher_approval_request WHERE decision_operation_id = ?",
                rs -> rs.next() ? rs.getString("approval_id") : null, operationId.toString());
    }

    public void updateCampaignStatus(String campaignId, String status, String actor) {
        jdbc.update("UPDATE voucher_campaign SET status = ?, update_time = CURRENT_TIMESTAMP(6), updated_by = ? "
                        + "WHERE campaign_id = ? AND status <> 'PENDING'",
                status, actor, campaignId);
    }

    public String campaignStatus(String campaignId) {
        return jdbc.query("SELECT status FROM voucher_campaign WHERE campaign_id = ?",
                rs -> rs.next() ? rs.getString("status") : null, campaignId);
    }

    public LocalDate campaignExpiresOn(String campaignId) {
        return jdbc.query("SELECT expires_on FROM voucher_campaign WHERE campaign_id = ?",
                rs -> rs.next() ? rs.getDate("expires_on").toLocalDate() : null, campaignId);
    }

    public VoucherCampaignVO campaign(String campaignId) {
        return jdbc.query("SELECT campaign_id, name, voucher_type, value_amount, threshold_amount, audience, scene, "
                        + "claimed_count, quota, redeemed_count, expires_on, status FROM voucher_campaign WHERE campaign_id = ?",
                (rs, row) -> campaign(rs.getString("campaign_id"), rs.getString("name"), rs.getString("voucher_type"),
                        rs.getBigDecimal("value_amount"), rs.getBigDecimal("threshold_amount"), rs.getString("audience"),
                        rs.getString("scene"), rs.getInt("claimed_count"), rs.getInt("quota"), rs.getInt("redeemed_count"),
                        rs.getDate("expires_on").toLocalDate().toString(), rs.getString("status")), campaignId)
                .stream().findFirst().orElse(null);
    }

    private static VoucherCampaignVO campaign(String id, String name, String type, BigDecimal value,
            BigDecimal threshold, String audience, String scene, int claimed, int quota, int redeemed,
            String expires, String status) {
        String faceValue = "满减券".equals(type) ? "满 ¥" + amount(threshold) + " 减 ¥" + amount(value)
                : "次卡券".equals(type) ? amount(value) + " 次" : "¥" + amount(value);
        return new VoucherCampaignVO(id, name, type, faceValue, audience, scene, claimed, quota, redeemed, expires, status);
    }

    private static String amount(BigDecimal value) {
        return value == null ? "0.00" : value.setScale(2).toPlainString();
    }

    private static boolean hasApprovalDepartment(CreateVoucherCampaignDTO request) {
        return request.approvalDepartment() != null && !request.approvalDepartment().isBlank();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static boolean equal(Object first, Object second) {
        return java.util.Objects.equals(first, second);
    }

    private static String statusLabel(String status) {
        return switch (status) {
            case "APPROVED" -> "已通过";
            case "RETURNED" -> "已退回";
            default -> "待审核";
        };
    }
}
