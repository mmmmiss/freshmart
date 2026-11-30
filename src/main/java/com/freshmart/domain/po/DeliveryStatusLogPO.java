package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 配送状态留痕
 * <p>表：delivery_status_log
 */
@Data
@TableName("delivery_status_log")
public class DeliveryStatusLogPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long deliveryId;

    private String fromStatus;

    private String toStatus;

    private String operator;

    private String remark;

    private LocalDateTime createdAt;

}
