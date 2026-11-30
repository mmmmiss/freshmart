package com.freshmart.common.lock;

import java.time.LocalDate;

/**
 * 定时任务的锁键。
 *
 * <p>命名规则：{@code job:<任务名>} 或 {@code job:<任务名>:<日期>}。
 * 带日期的是"每天只该干一次"的任务（截单、排产、对账、签收），
 * 不带日期的是"这一轮只能有一个实例在跑"的任务（关单、退款补偿、替换超时）。
 *
 * <p>定时任务和运营台的手动触发用**同一个键**：否则点"手动截单"时
 * 正好撞上 23:00 的定时任务，两张批次的采购单会同时生成。
 */
public final class JobLockKeys {

    private JobLockKeys() {
    }

    /** 截单：一个履约日只截一次 */
    public static String batchClose(LocalDate salesDate) {
        return "job:batch-close:" + salesDate;
    }

    /** 超时关单：每 30 秒一轮，同一时刻只允许一个实例扫 */
    public static final String CLOSE_EXPIRED = "job:close-expired";

    /** 幂等记录清理：每天 03:30 */
    public static final String IDEMPOTENT_CLEANUP = "job:idempotent-cleanup";

    /** 退款补偿：每 60 秒一轮 */
    public static final String REFUND_RETRY = "job:refund-retry";

    /** 卡在 PROCESSING 的退款单回收：每 60 秒一轮（先查渠道再决定成功/失败） */
    public static final String REFUND_RECOVER = "job:refund-recover";

    /** 替换超时放弃：每 30 分钟一轮 */
    public static final String SUBSTITUTE_EXPIRE = "job:substitute-expire";

    /** 每日排产：给未来几天补库存行 */
    public static String stockInit(LocalDate salesDate) {
        return "job:stock-init:" + salesDate;
    }

    /** 库存三本账对账：每天 02:00 */
    public static String stockReconcile(LocalDate salesDate) {
        return "job:stock-reconcile:" + salesDate;
    }

    /** 自提超时自动签收：每天 00:00 */
    public static String autoSign(LocalDate before) {
        return "job:auto-sign:" + before;
    }
}
