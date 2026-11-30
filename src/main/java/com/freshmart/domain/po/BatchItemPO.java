package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 批次明细
 * <p>表：batch_item
 */
@Data
@TableName("batch_item")
public class BatchItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long batchId;

    private Long skuId;

    /** 预占数量 */
    private Integer orderQty;

    private Long estAmountCent;

    /** 缺货数量 */
    private Integer shortageQty;

    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
