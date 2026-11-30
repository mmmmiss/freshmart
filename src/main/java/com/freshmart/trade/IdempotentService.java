package com.freshmart.trade;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.ResultCode;
import com.freshmart.common.BizException;
import com.freshmart.domain.po.IdempotentRecordPO;
import com.freshmart.mapper.IdempotentRecordMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 幂等表操作，与下单主流程在**同一个事务**里。
 * <p>早期版本用 REQUIRES_NEW 嵌套事务，40 并发时每个请求同时占用 2 条连接，
 * 直接把连接池打满（Connection is not available）。改成同事务后：
 * <ul>
 *   <li>下单成功 → 订单与幂等记录一起提交，状态置 1</li>
 *   <li>下单失败 → 一起回滚，记录消失，同一个 requestId 可以正常重试</li>
 *   <li>并发重复提交 → (biz_type, idem_key) 唯一键冲突，直接返回"请勿重复提交"</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotentService {

    public static final String BIZ_ORDER = "ORDER";
    public static final int STATUS_PROCESSING = 0;
    public static final int STATUS_SUCCESS = 1;

    private final IdempotentRecordMapper mapper;

    public IdempotentRecordPO find(String bizType, String key) {
        return mapper.selectOne(Wrappers.<IdempotentRecordPO>lambdaQuery()
                .eq(IdempotentRecordPO::getBizType, bizType)
                .eq(IdempotentRecordPO::getIdemKey, key));
    }

    /**
     * 占位；返回 false 表示已被并发请求占用。
     * 注意：这里的写操作属于调用方的事务，失败会随调用方一起回滚。
     */
    public boolean acquire(String bizType, String key, String digest, int expireDays) {
        IdempotentRecordPO po = new IdempotentRecordPO();
        po.setBizType(bizType);
        po.setIdemKey(key);
        po.setRequestDigest(digest);
        po.setStatus(STATUS_PROCESSING);
        po.setExpireAt(LocalDateTime.now().plusDays(expireDays));
        try {
            mapper.insert(po);
            return true;
        } catch (DuplicateKeyException e) {
            log.debug("幂等键已被占用 biz={} key={}", bizType, key);
            return false;
        }
    }

    /** 成功后回写订单号，重放时直接返回这个结果 */
    public void markSuccess(String bizType, String key, String result) {
        // 直接按唯一键更新，不再先查一次：压测时这里每单多一条 SELECT，
        // 而 (biz_type, idem_key) 本来就有唯一索引，更新影响 0 行才说明记录丢了
        int rows = mapper.update(null, Wrappers.<IdempotentRecordPO>lambdaUpdate()
                .set(IdempotentRecordPO::getStatus, STATUS_SUCCESS)
                .set(IdempotentRecordPO::getResultJson, result)
                .eq(IdempotentRecordPO::getBizType, bizType)
                .eq(IdempotentRecordPO::getIdemKey, key));
        if (rows == 0) {
            throw new BizException(ResultCode.SYSTEM_ERROR, "幂等记录丢失");
        }
    }
}
