package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class BatchVO {

    private Long id;
    private String batchNo;
    private LocalDate salesDate;
    private Long pointId;
    private String pointName;
    private String status;
    private Integer orderCount;
    private Integer itemQty;
    private LocalDateTime closedAt;
    private List<ItemVO> items;

    @Data
    public static class ItemVO {
        private Long skuId;
        private String skuName;
        private Integer orderQty;
        private Long estAmountCent;
        private Integer shortageQty;
    }
}
