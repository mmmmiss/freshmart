package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 幂等表
 * <p>表：idempotent_record
 */
@Data
@TableName("idempotent_record")
public class IdempotentRecordPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** ORDER/PAY/REFUND/... */
    private String bizType;

    /** 幂等键 */
    private String idemKey;

    /** 请求摘要，防同键不同参 */
    private String requestDigest;

    /** 首次执行结果，重放直接返回 */
    private String resultJson;

    /** 0执行中 1成功 2失败 */
    private Integer status;

    /** 过期时间（7天） */
    private LocalDateTime expireAt;

    private LocalDateTime createdAt;

}
