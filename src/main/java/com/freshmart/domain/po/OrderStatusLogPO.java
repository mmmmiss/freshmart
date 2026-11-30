package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 订单状态变更留痕（排查+对账依据）
 * <p>表：order_status_log
 */
@Data
@TableName("order_status_log")
public class OrderStatusLogPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private String fromStatus;

    private String toStatus;

    /** SYSTEM/USER/ADMIN */
    private String operator;

    private String remark;

    private LocalDateTime createdAt;

}
