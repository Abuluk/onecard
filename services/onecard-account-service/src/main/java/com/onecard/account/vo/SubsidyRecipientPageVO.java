package com.onecard.account.vo;

import java.util.List;

public record SubsidyRecipientPageVO(List<SubsidyRecipientVO> items, int page, int size, long totalElements) {
    public SubsidyRecipientPageVO {
        items = List.copyOf(items);
    }
}
