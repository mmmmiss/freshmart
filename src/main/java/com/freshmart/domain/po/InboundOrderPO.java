package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 到货单
 * <p>表：inbound_order
 */
@Data
@TableName("inbound_order")
public class InboundOrderPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String inboundNo;

    private Long poId;

    private Long supplierId;

    /** CREATED/RECEIVING/DONE */
    private String status;

    private LocalDateTime receivedAt;

    private Long operatorId;

    private LocalDateTime createdAt;

}
