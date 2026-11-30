package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 库存流水（DB 为准，Redis 可重建）
 * <p>表：stock_reserve_log
 */
@Data
@TableName("stock_reserve_log")
public class StockReserveLogPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private LocalDate salesDate;

    private Long skuId;

    private Long orderId;

    /** 正=占用 负=释放 */
    private Integer changeQty;

    /** RESERVE/RELEASE/DEDUCT/CORRECT */
    private String changeType;

    /** 预占幂等键 orderId:skuId:type */
    private String idemKey;

    private String remark;

    private LocalDateTime createdAt;

}
