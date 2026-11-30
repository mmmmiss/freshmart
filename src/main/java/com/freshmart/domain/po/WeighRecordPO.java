package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 称重记录（差异金额的唯一计算依据）
 * <p>表：weigh_record
 */
@Data
@TableName("weigh_record")
public class WeighRecordPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private Long orderItemId;

    /** W0 */
    private Integer estWeightG;

    /** W1 */
    private Integer actualWeightG;

    /** W1-W0 */
    private Integer diffG;

    /** 差异率，万分比（-1000 = -10%） */
    private Integer diffRateBp;

    /** NONE/REFUND/SUPPLEMENT/MANUAL */
    private String action;

    private Long refundCent;

    private Long operatorId;

    private LocalDateTime createdAt;

}
