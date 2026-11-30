package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 供应商
 * <p>表：supplier
 */
@Data
@TableName("supplier")
public class SupplierPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 供应商名称 */
    private String name;

    private String contact;

    private String phone;

    /** 默认损耗率(%)，采购量 = 预占量*(1+loss_rate) */
    private Integer lossRate;

    private Integer status;

    private LocalDateTime createdAt;

}
