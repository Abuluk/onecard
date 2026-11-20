package com.onecard.transaction.service;

import com.onecard.transaction.dto.OfflineReviewResultDTO;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class AccountReviewEventHandler {
    private final ObjectMapper json;
    private final OfflineReviewService review;

    public AccountReviewEventHandler(ObjectMapper json, OfflineReviewService review) {
        this.json = json;
        this.review = review;
    }

    public void handle(byte[] body) {
        JsonNode event = json.readTree(body);
        String type = text(event, "eventType");
        String expectedDecision = switch (type) {
            case "RESERVATION_REVIEW_APPROVED" -> "APPROVED";
            case "RESERVATION_REVIEW_REJECTED" -> "COMPENSATING";
            case "RESERVATION_REVIEW_COMPENSATED" -> "COMPENSATED";
            default -> throw new IllegalArgumentException("Unsupported account review event type");
        };
        if (event.path("schemaVersion").asInt() != 1 || !"RESERVATION".equals(text(event, "aggregateType"))) {
            throw new IllegalArgumentException("Unsupported account review event envelope");
        }
        JsonNode payload = json.readTree(text(event, "payload"));
        String decision = text(payload, "decision");
        String reservationId = text(payload, "reservationId");
        if (!expectedDecision.equals(decision) || !reservationId.equals(text(event, "aggregateId"))) {
            throw new IllegalArgumentException("Account review event content mismatch");
        }
        JsonNode journal = payload.get("journalId");
        UUID journalId = journal == null || journal.isNull() ? null : UUID.fromString(journal.asString());
        JsonNode amount = payload.get("amount");
        if (amount == null || !amount.isNumber()) throw new IllegalArgumentException("Invalid review event amount");
        review.applyReviewResult(new OfflineReviewResultDTO(text(event, "eventId"), text(event, "operationId"),
                text(payload, "holdOperationId"), UUID.fromString(reservationId), new BigDecimal(amount.asString()),
                OfflineReviewResultDTO.Decision.valueOf(decision), journalId));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.asString().isBlank()) {
            throw new IllegalArgumentException("Invalid account review event field: " + field);
        }
        return value.asString();
    }
}
