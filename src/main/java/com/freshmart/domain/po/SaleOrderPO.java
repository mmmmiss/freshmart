package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 订单
 * <p>表：sale_order
 */
@Data
@TableName("sale_order")
public class SaleOrderPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 业务单号 */
    private String orderNo;

    private Long userId;

    /** 自提点，一单只能一个点 */
    private Long pointId;

    /** 履约日（次日） */
    private LocalDate salesDate;

    /** PENDING_PAY/PAID/SORTING/SORTED/DELIVERING/ARRIVED/COMPLETED/PARTIAL_COMPLETED/CANCELLED/REFUNDING */
    private String status;

    /** 商品金额 */
    private Long itemAmountCent;

    /** 实付金额 */
    private Long payAmountCent;

    /** 已退金额 */
    private Long refundAmountCent;

    private LocalDateTime payTime;

    /** 支付超时时间（创建+15min） */
    private LocalDateTime expireTime;

    private String remark;

    /** 补发单来源的原订单号；普通订单为 null */
    private String originOrderNo;

    /** 前端 requestId，防重复下单 */
    private String idempotentKey;

    /** 乐观锁 */
    @Version
    private Integer version;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
