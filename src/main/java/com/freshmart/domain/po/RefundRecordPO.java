package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 退款流水（称重/缺货自动退款也走这里）
 * <p>表：refund_record
 */
@Data
@TableName("refund_record")
public class RefundRecordPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String refundNo;

    /** 自动退款时为空 */
    private Long afterSaleId;

    private Long orderId;

    /** 来源: LATE_PAY 迟到支付 / DUPLICATE_PAY 重复支付 / AFTER_SALE 售后 */
    private String sourceType;

    /** 来源单号（如 payNo），与 source_type 组成唯一键 */
    private String sourceNo;

    private Long amountCent;

    /** 渠道退款流水 */
    private String channelTradeNo;

    /** INIT/PROCESSING/SUCCESS/FAILED */
    private String status;

    private Integer retryCount;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
