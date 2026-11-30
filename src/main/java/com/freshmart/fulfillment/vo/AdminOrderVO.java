package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 运营台的订单视图：一单一行，带购买人和自提点。
 * <p>为什么单独建 VO 而不是复用 {@code OrderListItemVO}：用户端只看自己的单，
 * 运营要看"谁买的、送到哪个点、这单现在卡在哪个环节"，字段完全不同。
 */
@Data
public class AdminOrderVO {

    private Long id;
    private String orderNo;
    private String status;
    private String statusCn;

    private LocalDate salesDate;
    private Long pointId;
    private String pointName;
    private String pointAddress;

    private Long userId;
    private String userPhone;
    private String userNickname;

    private Long payAmountCent;
    private Long refundAmountCent;
    private Integer itemCount;
    private LocalDateTime payTime;
    private LocalDateTime createdAt;

    /** 详情才返回 */
    private List<ItemVO> items;
    private List<LogVO> logs;

    @Data
    public static class ItemVO {
        private Long id;
        private String skuName;
        private Integer quantity;
        private Long unitPriceCent;
        private Long itemAmountCent;
        /** 正常 / SHORTAGE 缺货 */
        private String status;
        private Integer estWeightG;
        private Integer actualWeightG;
        private Long refundCent;
        /** 替换后的 SKU（没替换过为 null） */
        private Long substituteSkuId;
        private String substituteName;
        /** 行状态中文：正常 / 缺货 / 待替换 / 已替换 */
        private String statusCn;
    }

    @Data
    public static class LogVO {
        private String fromStatus;
        private String toStatus;
        private String operator;
        private String remark;
        private LocalDateTime createdAt;
    }
}
