package com.freshmart.settlement.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class RefundVO {

    private String refundNo;
    private Long orderId;
    private String sourceType;
    private Long amountCent;
    private String status;
    private Integer retryCount;
    private String message;
}
