package com.freshmart.trade.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** 发起支付的结果（真实项目这里返回渠道的 prepay 参数） */
@Data
@Builder
public class PayCreateVO {

    private String payNo;
    private String orderNo;
    private Long amountCent;
    private String channel;
    private String status;
    /** 渠道支付参数，模拟环境为空 */
    private String payParams;
    /** 订单支付截止时间 */
    private LocalDateTime expireTime;
}
