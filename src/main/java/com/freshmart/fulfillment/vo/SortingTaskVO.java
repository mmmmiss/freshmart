package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class SortingTaskVO {

    private Long id;
    private String taskNo;
    private Long batchId;
    private String orderNo;
    private Long skuId;
    private String skuName;
    private Integer planQty;
    /** 该行的标称总重量 */
    private Integer estWeightG;
    private String status;
    private LocalDateTime finishedAt;
}
