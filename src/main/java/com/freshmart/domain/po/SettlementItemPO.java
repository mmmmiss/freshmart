package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 对账明细（差额归因）
 * <p>表：settlement_item
 */
@Data
@TableName("settlement_item")
public class SettlementItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long settlementId;

    private Long orderId;

    private Long orderAmountCent;

    private Long paidAmountCent;

    private Long refundAmountCent;

    private Long diffCent;

    /** WEIGH/SHORTAGE/SUBSTITUTE/DELIVERY/PAY/NONE */
    private String diffType;

    private LocalDateTime createdAt;

}
