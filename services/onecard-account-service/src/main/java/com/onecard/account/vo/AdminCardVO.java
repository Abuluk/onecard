package com.onecard.account.vo;

import java.util.UUID;

public record AdminCardVO(UUID cardId, String issuer, String status) {
}
