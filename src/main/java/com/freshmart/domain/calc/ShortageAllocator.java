package com.freshmart.domain.calc;

import java.util.ArrayList;
import java.util.List;

/**
 * 缺货分配——纯函数，不碰数据库。
 *
 * <p>规则（docs/01 §7）：到货不足时按**支付时间先到先得**，支付早的先满足；
 * 一个订单行只能「部分满足」，剩下那部分记缺货并退款。
 *
 * <p>这个类只负责「给定到货量和一串按支付时间排好序的需求，算出每行分到多少、缺多少、退多少」。
 * 排序由调用方（{@code AllocationService}）用 SQL 的 {@code order by pay_time} 保证，
 * 这样「谁先付谁先得」这件事是确定性的，事后可以复算。
 */
public final class ShortageAllocator {

    /**
     * @param itemId       订单行 ID
     * @param quantity     该行需要的数量
     * @param unitPriceCent 单价（分）
     */
    public record Demand(long itemId, int quantity, long unitPriceCent) {
    }

    /**
     * @param itemId      订单行 ID
     * @param allocatedQty 分到的数量
     * @param shortageQty  缺的数量
     * @param refundCent   这一行要退的钱（缺货数量 × 单价）
     */
    public record Line(long itemId, int quantity, int allocatedQty, int shortageQty, long refundCent) {
        public boolean hasShortage() {
            return shortageQty > 0;
        }
    }

    public record Result(List<Line> lines, int allocatedQty, int shortageQty,
                         long refundCent, int shortageLineCount) {
    }

    private ShortageAllocator() {
    }

    /**
     * @param actualQty 这个 SKU 的实际到货量（负数按 0 处理）
     * @param demands   按支付时间升序排好的需求
     */
    public static Result allocate(int actualQty, List<Demand> demands) {
        int remaining = Math.max(actualQty, 0);
        List<Line> lines = new ArrayList<>(demands.size());
        int allocatedTotal = 0;
        int shortageTotal = 0;
        long refundTotal = 0;
        int shortageLines = 0;

        for (Demand d : demands) {
            int need = Math.max(d.quantity(), 0);
            int alloc = Math.min(remaining, need);
            remaining -= alloc;

            int shortQty = need - alloc;
            long refundCent = shortQty == 0 ? 0L : d.unitPriceCent() * shortQty;

            lines.add(new Line(d.itemId(), need, alloc, shortQty, refundCent));

            allocatedTotal += alloc;
            if (shortQty > 0) {
                shortageTotal += shortQty;
                refundTotal += refundCent;
                shortageLines++;
            }
        }

        return new Result(List.copyOf(lines), allocatedTotal, shortageTotal, refundTotal, shortageLines);
    }
}
