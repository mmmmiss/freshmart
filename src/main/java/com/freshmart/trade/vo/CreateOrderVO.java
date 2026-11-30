package com.freshmart.trade.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 下单结果 */
@Data
@Builder
public class CreateOrderVO {

    private String orderNo;
    private LocalDate salesDate;
    private Long payAmountCent;
    private String status;
    /** 支付截止时间，超时自动关单并释放库存 */
    private LocalDateTime expireTime;
    /** true = 命中幂等，返回的是首次下单的结果 */
    private Boolean repeated;
}
