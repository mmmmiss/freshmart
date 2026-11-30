package com.freshmart.common.lock;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 跨实例互斥执行（Redisson RLock）。
 *
 * <p>为什么定时任务必须加锁：{@code @Scheduled} 的语义是"每个实例各自触发"，
 * 部署两台机器时 23:00 会截两次单、退款补偿会同一批跑两遍、自提会签收两次。
 * 单机时看不出问题，一上多实例就是资损。
 *
 * <p>为什么用 {@code tryLock(waitTime, unit)} 而不是带 leaseTime 的版本：
 * 不带 leaseTime 会启用 Redisson 的看门狗（默认 30 秒续一次，直到线程结束），
 * 任务跑多久锁就续多久；带 leaseTime 则到点强制释放，长任务会被另一个实例插进来。
 *
 * <p>锁是"尽力而为"的一层：真正的一致性仍然靠数据库（唯一键、状态机、幂等键），
 * 锁只负责别让两个实例同时干同一件事。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DistributedLock {

    /** 统一前缀，方便在 Redis 里 ls 出所有锁 */
    private static final String PREFIX = "fm:lock:";

    private final RedissonClient redisson;

    /**
     * 拿到锁才执行任务。
     *
     * @param waitMillis 等锁的最长时间；定时任务传 0（拿不到就跳过），手动触发传 2000（等正在跑的那次结束）
     * @return true = 本次真的执行了；false = 锁在别处，跳过
     */
    public boolean tryRun(String key, long waitMillis, Runnable task) {
        RLock lock = redisson.getLock(PREFIX + key);
        boolean locked = false;
        try {
            locked = lock.tryLock(waitMillis, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.info("任务 {} 正在别处执行，本次跳过", key);
                return false;
            }
            task.run();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("等锁被中断 key={}", key);
            return false;
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 拿到锁才执行并返回结果；拿不到返回 {@code null}（调用方负责转成"已被其他实例执行"）。
     */
    public <T> T callOrSkip(String key, long waitMillis, Supplier<T> task) {
        RLock lock = redisson.getLock(PREFIX + key);
        boolean locked = false;
        try {
            locked = lock.tryLock(waitMillis, TimeUnit.MILLISECONDS);
            if (!locked) {
                log.info("任务 {} 正在别处执行，本次跳过", key);
                return null;
            }
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("等锁被中断 key={}", key);
            return null;
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
