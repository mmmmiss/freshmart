package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 配送单
 * <p>表：delivery_order
 */
@Data
@TableName("delivery_order")
public class DeliveryOrderPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String deliveryNo;

    private Long batchId;

    private Long pointId;

    private Long routeId;

    private String driverName;

    private String driverPhone;

    /** PENDING/ASSIGNED/LOADED/IN_TRANSIT/ARRIVED/SIGNED/EXCEPTION */
    private String status;

    private LocalDateTime planArriveAt;

    private LocalDateTime arrivedAt;

    private LocalDateTime signedAt;

    /** 1=超时自动签收 */
    private Integer autoSigned;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
