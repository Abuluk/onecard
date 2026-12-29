package com.onecard.account.vo;

import com.onecard.account.dto.MyCardStatus;
import java.util.UUID;

public record MyCardVO(UUID cardId, String issuer, MyCardStatus status) {
}
