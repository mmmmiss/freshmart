package com.freshmart.trade.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 下单预览：算价 + 校验截单/库存，不落库 */
@Data
public class OrderPreviewVO {

    private LocalDate salesDate;
    private LocalTime cutOffTime;
    private Integer itemCount;
    private Long totalAmountCent;
    /** 全部行都满足库存才为 true */
    private Boolean canSubmit;
    private List<PreviewItemVO> items;

    @Data
    public static class PreviewItemVO {
        private Long skuId;
        private String skuName;
        private Long priceCent;
        private Integer quantity;
        private Integer estWeightG;
        private Long amountCent;
        private Integer availableQty;
        /** 库存是否足够 */
        private Boolean enough;
        private String message;
    }
}
