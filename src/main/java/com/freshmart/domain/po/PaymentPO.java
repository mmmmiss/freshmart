package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 支付流水
 * <p>表：payment
 */
@Data
@TableName("payment")
public class PaymentPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 支付单号 */
    private String payNo;

    private Long orderId;

    /** WECHAT/ALIPAY/MOCK */
    private String channel;

    private Long amountCent;

    /** INIT/SUCCESS/FAILED/REFUNDED */
    private String status;

    /** 渠道流水号，回调幂等键 */
    private String tradeNo;

    private LocalDateTime paidAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
