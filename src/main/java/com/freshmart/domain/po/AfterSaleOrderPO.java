package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 售后单
 * <p>表：after_sale_order
 */
@Data
@TableName("after_sale_order")
public class AfterSaleOrderPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String asNo;

    private Long orderId;

    /** 为空表示整单售后 */
    private Long orderItemId;

    private Long userId;

    /** REFUND/SUBSTITUTE/QUALITY */
    private String asType;

    private String reason;

    private Long amountCent;

    /** 幂等键：requestId 或「订单+类型+金额+原因」的摘要，唯一索引兜底防重复提交 */
    private String idemKey;

    /** INIT/AUDITING/APPROVED/REJECTED/PROCESSING/DONE */
    private String status;

    private String handleRemark;

    private LocalDateTime createdAt;

    private LocalDateTime handledAt;

}
