package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/**
 * 到货明细（actual < expect 即触发缺货分配）
 * <p>表：inbound_item
 */
@Data
@TableName("inbound_item")
public class InboundItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long inboundId;

    private Long skuId;

    private Integer expectQty;

    private Integer actualQty;

    /** 损耗量（运输损耗） */
    private Integer lossQty;

    private String remark;

}
