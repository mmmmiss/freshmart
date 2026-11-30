package com.freshmart.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 业务单号生成器。
 *
 * <p>格式：{@code 前缀(2) + yyyyMMddHHmmssSSS(17) + 5 位进程内自增序列}，共 24 字符，例如
 * {@code FM2026110822540723700001}。
 *
 * <p>为什么不用「秒级时间戳 + 4 位随机数」：压测时 50 并发下单，同秒内会生成 300+ 个号，
 * 4 位随机（1 万种可能）按生日问题算，撞号概率约 1.4%，实测 2000 单失败 28 单
 * （{@code Duplicate entry ... for key 'sale_order.uk_order_no'}）。改成毫秒 + 自增序列后：
 * 同一毫秒内的并发生成由 {@link AtomicInteger} 保证不重复，跨毫秒由时间戳区分。
 *
 * <p>边界：这是**单机**方案，序列在进程内自增，多实例部署时需要换成雪花算法（带 workerId）
 * 或号段服务。个人项目只有一台应用，够用且可读。
 */
public final class BizNoGenerator {

    private static final DateTimeFormatter MS_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final int SEQ_MOD = 100_000;
    private static final AtomicInteger SEQ = new AtomicInteger(0);

    private BizNoGenerator() {
    }

    public static String next(String prefix) {
        return prefix + LocalDateTime.now().format(MS_FMT)
                + String.format("%05d", Math.floorMod(SEQ.getAndIncrement(), SEQ_MOD));
    }
}
