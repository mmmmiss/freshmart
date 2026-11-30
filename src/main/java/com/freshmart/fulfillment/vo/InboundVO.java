package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class InboundVO {

    private Long id;
    private String inboundNo;
    private Long poId;
    private String poNo;
    private Long supplierId;
    private String status;
    private LocalDateTime receivedAt;
    private List<ItemVO> items;

    @Data
    public static class ItemVO {
        private Long skuId;
        private String skuName;
        private Integer expectQty;
        private Integer actualQty;
        private Integer lossQty;
    }
}
