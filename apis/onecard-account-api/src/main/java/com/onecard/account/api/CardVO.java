package com.onecard.account.api;

import java.util.UUID;

public record CardVO(UUID cardId, String issuer, CardStatus status, UUID accountId) {
}
