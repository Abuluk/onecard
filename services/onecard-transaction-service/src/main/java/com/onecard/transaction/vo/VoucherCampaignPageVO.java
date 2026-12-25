package com.onecard.transaction.vo;

import java.util.List;

public record VoucherCampaignPageVO(List<VoucherCampaignVO> items, int page, int size, long totalElements) {
    public VoucherCampaignPageVO {
        items = List.copyOf(items);
    }
}
