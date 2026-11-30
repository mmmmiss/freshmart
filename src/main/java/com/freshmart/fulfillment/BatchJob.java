package com.freshmart.fulfillment;

import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.fulfillment.vo.CloseResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 每天 23:00 自动截单：把「明天」的订单固定下来，再去采购。
 * <p>为什么必须 23:00 跑：晚一分钟，用户就能多买一分钟，
 * 采购量就会和实际需求对不上（多买 = 损耗，少买 = 缺货）。
 * <p>多实例部署时靠 {@link JobLockKeys#batchClose} 这个锁保证一个履约日只截一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchJob {

    private final BatchService batchService;
    private final DistributedLock lock;

    @Scheduled(cron = "0 0 23 * * ?")
    public void closeAtCutOff() {
        LocalDate salesDate = LocalDate.now().plusDays(1);
        boolean ran = lock.tryRun(JobLockKeys.batchClose(salesDate), 0, () -> {
            try {
                CloseResultVO r = batchService.close(salesDate);
                log.info("23:00 自动截单成功 salesDate={} 订单={} 批次={} 采购单={}",
                        salesDate, r.getOrderCount(), r.getBatchCount(), r.getPurchaseOrderCount());
            } catch (Exception e) {
                // 没有订单 / 已截过 / 异常都不该让定时任务挂掉，记录后由人工或补偿任务处理
                log.warn("23:00 自动截单未执行 salesDate={} 原因={}", salesDate, e.getMessage());
            }
        });
        if (!ran) {
            log.info("23:00 自动截单跳过 salesDate={}：别的实例已在执行", salesDate);
        }
    }
}
