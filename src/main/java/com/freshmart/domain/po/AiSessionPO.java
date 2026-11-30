package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 会话
 * <p>表：ai_session
 */
@Data
@TableName("ai_session")
public class AiSessionPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String sessionNo;

    private Long userId;

    /** 当前咨询关联订单 */
    private Long orderHint;

    /** 长会话滚动摘要：窗口外历史压缩后的要点 */
    private String summary;

    /** 已被摘要覆盖的最后一条消息 id，避免重复压缩 */
    private Long summaryUptoId;

    /** ACTIVE/WAITING_HUMAN/CLOSED */
    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
