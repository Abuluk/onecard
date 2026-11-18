package com.onecard.account.api.dto;

import java.util.UUID;

public record CardVO(UUID cardId, String issuer, CardStatus status, UUID accountId) {
}
