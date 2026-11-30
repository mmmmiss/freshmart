package com.freshmart.trade.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class OrderDetailVO {

    private String orderNo;
    private String status;
    /** 状态中文，用户端直接显示，不用前端再维护一份映射 */
    private String statusCn;
    private LocalDate salesDate;
    private Long pointId;
    private Long payAmountCent;
    private Long refundAmountCent;
    private LocalDateTime payTime;
    private LocalDateTime expireTime;
    private LocalDateTime createdAt;
    private List<ItemVO> items;

    @Data
    public static class ItemVO {
        private Long id;
        private Long skuId;
        private String skuName;
        private Long unitPriceCent;
        private Integer quantity;
        private Integer estWeightG;
        /** 分拣后回填 */
        private Integer actualWeightG;
        private Long itemAmountCent;
        private Long refundCent;
        /** NORMAL / SHORTAGE / SUBSTITUTED / REFUNDED */
        private String status;

        /** 缺货后被换成了什么：不填表示没换过 */
        private Long substituteSkuId;
        private String substituteName;
    }
}
