package com.freshmart.fulfillment.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDate;

/** 截单结果：这一次集单生成了多少批次、多少采购行 */
@Data
@Builder
public class CloseResultVO {

    private LocalDate salesDate;
    /** 参与集单的已支付订单数 */
    private int orderCount;
    /** 涉及的自提点批次数 */
    private int batchCount;
    /** 本次新创建的批次数（其余为增量更新） */
    private int newBatchCount;
    /** 生成的采购单数量（按供应商） */
    private int purchaseOrderCount;
    /** 采购明细行数 */
    private int purchaseItemCount;
    /** 涉及的商品 SKU 数 */
    private int skuCount;
    /** 该日已开始到货，采购单未重建 */
    private boolean purchaseSkipped;
    /** 给运营看的结果说明 */
    private String message;
}
