package com.freshmart.trade.vo;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class OrderListItemVO {

    private String orderNo;
    private String status;
    private LocalDate salesDate;
    private Long payAmountCent;
    private Long refundAmountCent;
    private LocalDateTime expireTime;
    private LocalDateTime createdAt;
}
