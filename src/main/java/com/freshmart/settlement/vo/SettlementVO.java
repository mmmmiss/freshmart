package com.freshmart.settlement.vo;

import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
public class SettlementVO {

    private Long id;
    private String settlementNo;
    private LocalDate salesDate;
    private Long pointId;
    private String pointName;
    private String status;
    /** 应收（未取消订单的应付合计） */
    private Long orderAmountCent;
    /** 实收（支付成功合计） */
    private Long paidAmountCent;
    /** 应退（退款单合计，不含失败） */
    private Long refundAmountCent;
    /** 差额 = 应收 - 实收 + 应退 */
    private Long diffCent;
    private List<ItemVO> items;

    @Data
    public static class ItemVO {
        private String orderNo;
        private Long orderAmountCent;
        private Long paidAmountCent;
        private Long refundAmountCent;
        private Long diffCent;
        /** WEIGH / SHORTAGE / LATE_PAY / DUPLICATE_PAY / AFTER_SALE / NONE */
        private String diffType;
    }
}
