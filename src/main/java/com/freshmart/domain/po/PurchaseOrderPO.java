package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 采购单
 * <p>表：purchase_order
 */
@Data
@TableName("purchase_order")
public class PurchaseOrderPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String poNo;

    private LocalDate salesDate;

    private Long supplierId;

    /** 第几轮采购：1=截单首采，2+=补采 */
    private Integer roundNo;

    /** CREATED/SENT/RECEIVED/CLOSED */
    private String status;

    /** 采购金额 */
    private Long totalAmountCent;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
