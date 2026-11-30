package com.freshmart.domain.calc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 缺货分配：先付先得 + 行级部分满足。
 * <p>入参顺序就是支付顺序（由 SQL 的 {@code order by pay_time} 保证）。
 */
class ShortageAllocatorTest {

    private static ShortageAllocator.Demand demand(long itemId, int qty, long price) {
        return new ShortageAllocator.Demand(itemId, qty, price);
    }

    @Test
    @DisplayName("到货 3 件、两人各要 5 件 → 先付的全拿 3 件仍缺 2，后付的缺 4")
    void firstPayFirstServed() {
        List<ShortageAllocator.Demand> demands = List.of(
                demand(101, 5, 100),
                demand(102, 4, 100));

        ShortageAllocator.Result r = ShortageAllocator.allocate(3, demands);

        assertThat(r.lines()).hasSize(2);

        ShortageAllocator.Line first = r.lines().get(0);
        assertThat(first.itemId()).isEqualTo(101);
        assertThat(first.allocatedQty()).isEqualTo(3);
        assertThat(first.shortageQty()).isEqualTo(2);
        assertThat(first.refundCent()).isEqualTo(200L);
        assertThat(first.hasShortage()).isTrue();

        ShortageAllocator.Line second = r.lines().get(1);
        assertThat(second.itemId()).isEqualTo(102);
        assertThat(second.allocatedQty()).isZero();
        assertThat(second.shortageQty()).isEqualTo(4);
        assertThat(second.refundCent()).isEqualTo(400L);

        assertThat(r.allocatedQty()).isEqualTo(3);
        assertThat(r.shortageQty()).isEqualTo(6);
        assertThat(r.refundCent()).isEqualTo(600L);
        assertThat(r.shortageLineCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("到货够 → 全部满足，无缺货无退款")
    void enoughStock() {
        ShortageAllocator.Result r = ShortageAllocator.allocate(10, List.of(
                demand(1, 3, 500),
                demand(2, 4, 500)));

        assertThat(r.shortageQty()).isZero();
        assertThat(r.refundCent()).isZero();
        assertThat(r.shortageLineCount()).isZero();
        assertThat(r.allocatedQty()).isEqualTo(7);
        assertThat(r.lines()).allMatch(l -> !l.hasShortage());
    }

    @Test
    @DisplayName("一件没到 → 所有行全缺")
    void nothingArrived() {
        ShortageAllocator.Result r = ShortageAllocator.allocate(0, List.of(
                demand(1, 2, 300),
                demand(2, 1, 900)));

        assertThat(r.allocatedQty()).isZero();
        assertThat(r.shortageQty()).isEqualTo(3);
        assertThat(r.refundCent()).isEqualTo(2 * 300L + 900L);
        assertThat(r.shortageLineCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("没有需求 → 空结果，不报错")
    void noDemand() {
        ShortageAllocator.Result r = ShortageAllocator.allocate(5, List.of());

        assertThat(r.lines()).isEmpty();
        assertThat(r.allocatedQty()).isZero();
        assertThat(r.shortageQty()).isZero();
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("到货量是负数（理论上不该出现）→ 按 0 处理，不抛异常")
    void negativeActual() {
        ShortageAllocator.Result r = ShortageAllocator.allocate(-5, List.of(demand(1, 2, 100)));

        assertThat(r.allocatedQty()).isZero();
        assertThat(r.shortageQty()).isEqualTo(2);
        assertThat(r.refundCent()).isEqualTo(200L);
    }

    @Test
    @DisplayName("行数量为 0 → 既不分也不缺")
    void zeroQuantityLine() {
        ShortageAllocator.Result r = ShortageAllocator.allocate(5, List.of(
                demand(1, 0, 100),
                demand(2, 2, 100)));

        assertThat(r.lines().get(0).allocatedQty()).isZero();
        assertThat(r.lines().get(0).shortageQty()).isZero();
        assertThat(r.lines().get(0).hasShortage()).isFalse();
        assertThat(r.lines().get(1).allocatedQty()).isEqualTo(2);
        assertThat(r.shortageQty()).isZero();
    }

    @Test
    @DisplayName("分配量守恒：分到的 + 缺的 = 要的")
    void conservation() {
        List<ShortageAllocator.Demand> demands = List.of(
                demand(1, 3, 100),
                demand(2, 5, 200),
                demand(3, 2, 300));

        ShortageAllocator.Result r = ShortageAllocator.allocate(6, demands);

        int need = demands.stream().mapToInt(ShortageAllocator.Demand::quantity).sum();
        assertThat(r.allocatedQty() + r.shortageQty()).isEqualTo(need);
        assertThat(r.allocatedQty()).isEqualTo(6);
        assertThat(r.refundCent()).isEqualTo(r.lines().stream().mapToLong(ShortageAllocator.Line::refundCent).sum());
    }
}
