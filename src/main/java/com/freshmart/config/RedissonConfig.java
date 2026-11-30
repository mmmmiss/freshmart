package com.freshmart.config;

import lombok.extern.slf4j.Slf4j;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * Redisson 客户端（只用于分布式锁，不接管业务 Redis 读写）。
 *
 * <p>为什么不用 {@code redisson-spring-boot-starter}：
 * starter 会自动把 {@code RedisConnectionFactory} 换成 Redisson 的实现，
 * 而这个项目最核心的库存预占是 {@code StringRedisTemplate} + Lua 脚本，
 * 换连接工厂等于把「零超卖」那条链路一起换掉。这里单独建一个 RedissonClient，
 * 两条通道各走各的，互不影响。
 *
 * <p>为什么需要分布式锁：8 个 {@code @Scheduled} 任务没有互斥，
 * 部署两台机器就会重复截单 / 重复退款 / 重复签收。锁的粒度见 {@code JobLockKeys}。
 */
@Slf4j
@Configuration
public class RedissonConfig {

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(RedisProperties props) {
        Config config = new Config();
        SingleServerConfig single = config.useSingleServer()
                .setAddress("redis://" + props.getHost() + ":" + props.getPort())
                .setDatabase(props.getDatabase())
                .setConnectionMinimumIdleSize(2)
                .setConnectionPoolSize(8)
                // 锁操作要尽快失败，不要让一个卡死的实例把别的实例一起拖住
                .setTimeout(toMillis(props.getTimeout()))
                .setConnectTimeout(toMillis(props.getConnectTimeout()))
                .setRetryAttempts(2)
                .setRetryInterval(200);
        if (StringUtils.hasText(props.getPassword())) {
            single.setPassword(props.getPassword());
        }
        log.info("Redisson 初始化：{}:{}/db{}", props.getHost(), props.getPort(), props.getDatabase());
        return Redisson.create(config);
    }

    private int toMillis(Duration d) {
        long ms = d == null ? 3000L : d.toMillis();
        return (int) Math.min(Math.max(ms, 1000L), 10_000L);
    }
}
