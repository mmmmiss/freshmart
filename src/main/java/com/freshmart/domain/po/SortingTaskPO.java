package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 分拣任务（一个订单行一个任务）
 * <p>表：sorting_task
 */
@Data
@TableName("sorting_task")
public class SortingTaskPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String taskNo;

    private Long batchId;

    private Long orderId;

    private Long orderItemId;

    private Long skuId;

    private Integer planQty;

    /** PENDING/DOING/DONE/SHORTAGE */
    private String status;

    private Long assigneeId;

    private Integer shortageQty;

    private LocalDateTime startedAt;

    private LocalDateTime finishedAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
