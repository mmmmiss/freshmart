package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 对账单（按 履约日 × 自提点）
 * <p>表：settlement
 */
@Data
@TableName("settlement")
public class SettlementPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String settlementNo;

    private LocalDate salesDate;

    private Long pointId;

    /** CREATED/CHECKING/MATCHED/DIFF/PROCESSED */
    private String status;

    /** 应收 */
    private Long orderAmountCent;

    /** 实收 */
    private Long paidAmountCent;

    /** 应退 */
    private Long refundAmountCent;

    /** 差额 = 应收 - 实收 + 应退 */
    private Long diffCent;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
