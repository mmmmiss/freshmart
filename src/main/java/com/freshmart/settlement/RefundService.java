package com.freshmart.settlement;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.settlement.vo.RefundVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退款执行：把 refund_record 从 INIT 推到 SUCCESS。
 *
 * <p>三个必须讲清楚的点：
 * <ol>
 *   <li><b>抢占</b>：状态条件更新 {@code INIT/FAILED → PROCESSING}，改到行才继续，抢不到就让别人跑。</li>
 *   <li><b>渠道幂等</b>：渠道侧用 {@code refundNo} 做幂等键。重试前先查渠道有没有退成功过，
 *       已经成功就直接落本地账，**绝不重复退钱**。</li>
 *   <li><b>落账原子</b>：渠道成功后的三张表（退款单 / 订单累计退款 / 售后单）交给
 *       {@link RefundSettlement#markSuccess} 在一个事务里做，不再出现"退款成功但账没加"的半截状态。</li>
 * </ol>
 *
 * <p>还有一个兜底：进程如果在"渠道成功、本地还没落账"之间被杀，退款单会卡在 PROCESSING，
 * 而常规补偿只扫 INIT/FAILED。所以 {@link #recoverStuckProcessing()} 每 60 秒把
 * 超时的 PROCESSING 捡回来，**先问渠道**再决定标成功还是回退重试。
 *
 * <p>本项目的渠道是 Mock（Redis 里两个 key：失败标记 + 流水），但上面这套
 * 「幂等键 + 查单 + 超时回收」换成真实支付渠道一样成立。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundService {

    private static final int MAX_RETRY = 5;

    /** 模拟渠道的失败注入：mockrefund:{refundNo} = FAIL */
    private static final String FAIL_KEY = "mockrefund:";
    /** 模拟渠道的退款流水（幂等键 = refundNo）：存在即代表渠道已退成功 */
    private static final String TXN_KEY = "mockrefund:txn:";
    private static final Duration TXN_TTL = Duration.ofDays(7);

    /** PROCESSING 超过这么久还没落账，认为那次执行已经死了，进入回收 */
    private static final int STUCK_MINUTES = 2;

    private final RefundRecordMapper refundMapper;
    private final StringRedisTemplate redis;
    private final DistributedLock lock;
    private final RefundSettlement settlement;

    /** 手动执行单笔 */
    public RefundVO execute(String refundNo) {
        RefundRecordPO r = refundMapper.selectOne(Wrappers.<RefundRecordPO>lambdaQuery()
                .eq(RefundRecordPO::getRefundNo, refundNo));
        if (r == null) {
            throw new BizException(ResultCode.NOT_FOUND, "退款单不存在");
        }
        return doExecute(r);
    }

    private RefundVO doExecute(RefundRecordPO r) {
        if ("SUCCESS".equals(r.getStatus())) {
            return toVO(r, "已退款成功，无需重复执行");
        }
        int rows = refundMapper.update(null, Wrappers.<RefundRecordPO>lambdaUpdate()
                .set(RefundRecordPO::getStatus, "PROCESSING")
                .eq(RefundRecordPO::getId, r.getId())
                .in(RefundRecordPO::getStatus, List.of("INIT", "FAILED")));
        if (rows == 0) {
            return toVO(r, "退款正在处理中");
        }

        // 渠道调用放在事务外：外部 IO 不能包在事务里
        boolean ok = callChannel(r);
        if (ok) {
            String txn = redis.opsForValue().get(TXN_KEY + r.getRefundNo());
            if (settlement.markSuccess(r, txn == null ? "-" : txn)) {
                r.setStatus("SUCCESS");
                return toVO(r, "退款成功");
            }
            // 落到这里说明已经被别人落过账（重复执行），不能再累加订单退款额
            r.setStatus("SUCCESS");
            return toVO(r, "已由其他实例完成退款");
        }

        settlement.markFailed(r);
        r.setStatus("FAILED");
        log.warn("退款失败 refundNo={} 第 {} 次", r.getRefundNo(),
                (r.getRetryCount() == null ? 0 : r.getRetryCount()) + 1);
        return toVO(r, "退款失败，稍后自动重试");
    }

    /**
     * 模拟渠道退款。
     *
     * <p>幂等键就是 {@code refundNo}：第一次调用写入渠道流水，之后无论重试多少次，
     * 都返回同一笔流水（真实渠道也是这个语义：同一商户退款单号只退一次）。
     */
    private boolean callChannel(RefundRecordPO r) {
        String txn = redis.opsForValue().get(TXN_KEY + r.getRefundNo());
        if (txn != null) {
            log.info("渠道已退过款，复用流水 refundNo={} txn={}", r.getRefundNo(), txn);
            return true;
        }
        String flag = redis.opsForValue().get(FAIL_KEY + r.getRefundNo());
        if ("FAIL".equals(flag)) {
            return false;
        }
        String channelTxn = "RF-TXN-" + Math.floorMod(r.getRefundNo().hashCode(), 1_000_000_000);
        redis.opsForValue().set(TXN_KEY + r.getRefundNo(), channelTxn, TXN_TTL);
        return true;
    }

    /** 每分钟扫描待退款（INIT / FAILED 且未超重试次数）；多实例靠锁互斥，只让一个实例扫 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void retryPending() {
        Boolean ran = lock.callOrSkip(JobLockKeys.REFUND_RETRY, 1_000, () -> {
            retryPendingNow();
            return Boolean.TRUE;
        });
        if (ran == null) {
            log.debug("退款补偿本轮由其他实例执行，跳过");
        }
    }

    private int retryPendingNow() {
        List<RefundRecordPO> list = refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                .in(RefundRecordPO::getStatus, List.of("INIT", "FAILED"))
                .lt(RefundRecordPO::getRetryCount, MAX_RETRY)
                .orderByAsc(RefundRecordPO::getId)
                .last("limit 50"));
        int ok = 0;
        for (RefundRecordPO r : list) {
            try {
                RefundVO vo = doExecute(r);
                if (vo.getMessage() != null && vo.getMessage().startsWith("退款成功")) {
                    ok++;
                }
            } catch (Exception e) {
                log.error("退款执行异常 refundNo={}", r.getRefundNo(), e);
            }
        }
        if (!list.isEmpty()) {
            log.info("退款重试完成：处理 {} 笔，成功 {} 笔", list.size(), ok);
        }
        return list.size();
    }

    /**
     * 回收卡死的 PROCESSING。
     *
     * <p>产生原因：渠道调用成功以后、本地三张表落账之前，进程被杀 / 实例被摘。
     * 这时候退款单是 PROCESSING，常规补偿扫不到它，会永远卡住。
     *
     * <p>处理原则是**先查渠道再决定**：
     * <ul>
     *   <li>渠道有流水 → 说明钱已经退了 → 直接落本地账（幂等，重复执行安全）</li>
     *   <li>渠道没流水 → 说明那一次没退成 → 退回 FAILED，让正常重试再来一遍</li>
     * </ul>
     * 反过来"看到 PROCESSING 就当失败重试"是会重复退钱的。
     */
    @Scheduled(fixedDelay = 60_000, initialDelay = 90_000)
    public void recoverStuckProcessing() {
        lock.tryRun(JobLockKeys.REFUND_RECOVER, 0, () -> {
            LocalDateTime before = LocalDateTime.now().minusMinutes(STUCK_MINUTES);
            List<RefundRecordPO> stuck = refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                    .eq(RefundRecordPO::getStatus, "PROCESSING")
                    .lt(RefundRecordPO::getUpdatedAt, before)
                    .orderByAsc(RefundRecordPO::getId)
                    .last("limit 50"));
            int recovered = 0;
            int reverted = 0;
            for (RefundRecordPO r : stuck) {
                try {
                    String txn = redis.opsForValue().get(TXN_KEY + r.getRefundNo());
                    if (txn != null) {
                        if (settlement.markSuccess(r, txn)) {
                            recovered++;
                        }
                    } else {
                        settlement.markFailed(r);
                        reverted++;
                    }
                } catch (Exception e) {
                    log.error("回收 PROCESSING 失败 refundNo={}", r.getRefundNo(), e);
                }
            }
            if (!stuck.isEmpty()) {
                log.info("退款卡单回收：扫描 {} 笔，补落账 {} 笔，退回重试 {} 笔",
                        stuck.size(), recovered, reverted);
            }
        });
    }

    private RefundVO toVO(RefundRecordPO r, String message) {
        return RefundVO.builder()
                .refundNo(r.getRefundNo())
                .orderId(r.getOrderId())
                .sourceType(r.getSourceType())
                .amountCent(r.getAmountCent())
                .status(r.getStatus())
                .retryCount(r.getRetryCount())
                .message(message)
                .build();
    }
}
