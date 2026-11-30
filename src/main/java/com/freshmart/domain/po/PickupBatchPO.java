package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 集单批次
 * <p>表：pickup_batch
 */
@Data
@TableName("pickup_batch")
public class PickupBatchPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String batchNo;

    private LocalDate salesDate;

    private Long pointId;

    /** CREATED/PURCHASING/INBOUND/SORTING/SORTED/DELIVERING/FINISHED/ABNORMAL */
    private String status;

    private Integer orderCount;

    private Integer itemQty;

    private LocalDateTime closedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
