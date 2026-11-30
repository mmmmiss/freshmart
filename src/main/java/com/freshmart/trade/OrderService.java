package com.freshmart.trade;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.IdempotentRecordPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.stock.StockRedisService;
import com.freshmart.stock.StockService;
import com.freshmart.trade.dto.CreateOrderDTO;
import com.freshmart.trade.dto.CreateOrderItemDTO;
import com.freshmart.trade.vo.CreateOrderVO;
import com.freshmart.trade.vo.OrderDetailVO;
import com.freshmart.trade.vo.OrderListItemVO;
import com.freshmart.trade.vo.OrderPreviewVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 下单主流程。
 * <p>链路：幂等占位 → 校验商品/自提点 → Redis 原子预占 → DB 落单 → DB 库存流水 → 标记幂等成功。
 * 任何一步失败：补偿释放 Redis，DB 由事务回滚。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final ProductSkuMapper skuMapper;
    private final PickupPointMapper pointMapper;
    private final IdempotentService idempotentService;
    private final StockRedisService stockRedis;
    private final StockService stockService;
    private final BusinessCalendar calendar;
    /** 预占之后再开事务，见 create() 上的注释 */
    private final TransactionTemplate tx;
    private final OrderLogService orderLogService;

    @Value("${business.pay-timeout-minutes:15}")
    private int payTimeoutMinutes;

    @Value("${business.idempotent-expire-days:7}")
    private int idempotentExpireDays;

    /** 下单预览：只算价和校验，不占库存 */
    public OrderPreviewVO preview(CreateOrderDTO dto) {
        LocalDate salesDate = calendar.salesDate();
        OrderPreviewVO vo = new OrderPreviewVO();
        vo.setSalesDate(salesDate);
        vo.setCutOffTime(calendar.cutOff());

        List<OrderPreviewVO.PreviewItemVO> items = new ArrayList<>();
        long total = 0;
        boolean allEnough = true;

        for (CreateOrderItemDTO it : dto.getItems()) {
            ProductSkuPO sku = requireSku(it.getSkuId());
            int available = stockRedis.current(salesDate, sku.getId());
            long amount = sku.getPriceCent() * it.getQuantity();

            OrderPreviewVO.PreviewItemVO item = new OrderPreviewVO.PreviewItemVO();
            item.setSkuId(sku.getId());
            item.setSkuName(sku.getName());
            item.setPriceCent(sku.getPriceCent());
            item.setQuantity(it.getQuantity());
            item.setEstWeightG(sku.getEstWeightG());
            item.setAmountCent(amount);
            item.setAvailableQty(available);
            item.setEnough(available >= it.getQuantity());
            item.setMessage(item.getEnough() ? "有货" : "仅剩 " + available + " 份");
            if (!item.getEnough()) {
                allEnough = false;
            }
            items.add(item);
            total += amount;
        }

        vo.setItems(items);
        vo.setItemCount(items.size());
        vo.setTotalAmountCent(total);
        vo.setCanSubmit(allEnough);
        return vo;
    }

    /**
     * 创建订单。幂等：同一 requestId 重复提交，返回首次结果（repeated=true）。
     *
     * <p><b>这里故意不加 {@code @Transactional}</b>：Redis 预占必须发生在事务之前。
     *
     * <p>早期版本是整个方法一个事务、且顺序是「幂等 INSERT → 自提点 SELECT → SKU SELECT → Redis 预占」，
     * 结果"售罄快速失败"变成了"先排队 1 秒再失败"：200 并发抢购、连接池 30，
     * 每个售罄请求都要占一个连接做 3 次数据库往返（压测实测 P99 1.5s，最小延迟也有 711ms）。
     * 现在改成：**先 Redis 原子预占（失败连数据库连接都不占）→ 再进事务落库**。
     */
    public CreateOrderVO create(Long userId, CreateOrderDTO dto) {
        // 请求摘要：用户 + 自提点 + 商品行（排序后）的 SHA-256 前 32 位，见 RequestDigest
        String digest = RequestDigest.of(userId, dto.getPointId(),
                dto.getItems().stream()
                        .map(i -> new RequestDigest.Item(i.getSkuId(), i.getQuantity()))
                        .toList());
        LocalDate salesDate = calendar.salesDate();
        List<CreateOrderItemDTO> items = dto.getItems();
        for (CreateOrderItemDTO it : items) {
            if (it.getQuantity() == null || it.getQuantity() <= 0) {
                throw new BizException(ResultCode.PARAM_INVALID, "购买数量必须大于 0");
            }
        }

        // 第一步：Redis 原子预占（快速失败）——售罄在这里直接返回，一个数据库连接都不占
        List<CreateOrderItemDTO> reserved = new ArrayList<>();
        try {
            for (CreateOrderItemDTO it : items) {
                stockRedis.reserve(salesDate, it.getSkuId(), it.getQuantity());
                reserved.add(it);
            }
        } catch (RuntimeException e) {
            releaseReserved(salesDate, reserved);
            throw e;
        }

        // 第二步：进事务落库（幂等校验也放这里：重复提交是少数，让它多付一次预占+释放）
        Outcome outcome;
        try {
            outcome = tx.execute(status -> doCreate(userId, dto, digest, salesDate, items));
        } catch (RuntimeException e) {
            releaseReserved(salesDate, reserved);
            log.warn("下单失败已回滚 requestId={} reason={}", dto.getRequestId(), e.getMessage());
            throw e;
        }
        if (outcome.replay()) {
            // 幂等重放：返回的是历史订单，本次预占要还回去，否则库存被白占一份
            releaseReserved(salesDate, reserved);
        }
        return outcome.vo();
    }

    /** 事务内的结果：replay=true 表示这次是重复提交，调用方要把预占还回去 */
    private record Outcome(CreateOrderVO vo, boolean replay) {
    }

    private void releaseReserved(LocalDate salesDate, List<CreateOrderItemDTO> reserved) {
        reserved.forEach(it -> stockRedis.release(salesDate, it.getSkuId(), it.getQuantity()));
    }

    /** 真正落库的部分（幂等键、自提点/SKU 校验、订单 + 行 + 流水），全部跑在调用方的事务里 */
    private Outcome doCreate(Long userId, CreateOrderDTO dto, String digest,
                             LocalDate salesDate, List<CreateOrderItemDTO> items) {
        // 先抢幂等键（INSERT）而不是先查：正常下单（绝大多数）省掉一条 SELECT，
        // 只有重复提交这条异常路径才去查记录做比对
        boolean acquired = idempotentService.acquire(IdempotentService.BIZ_ORDER,
                dto.getRequestId(), digest, idempotentExpireDays);
        if (!acquired) {
            IdempotentRecordPO rec = idempotentService.find(IdempotentService.BIZ_ORDER, dto.getRequestId());
            if (rec == null) {
                // 抢键失败但查不到：说明对方刚回滚了，让用户重试
                throw new BizException(ResultCode.REPEAT_SUBMIT);
            }
            // 同一个 requestId 必须是「同一次提交」：参数变了说明前端复用了键或有人在篡改，直接拒绝，
            // 绝不能把上一单的结果返回给他（那是更严重的错误：用户以为下的是 A，实际拿到 B 的单）
            if (!digest.equals(rec.getRequestDigest())) {
                throw new BizException(ResultCode.PARAM_INVALID,
                        "requestId 已被用于另一笔订单，请刷新页面后重新提交");
            }
            if (rec.getStatus() != null && rec.getStatus() == IdempotentService.STATUS_SUCCESS) {
                return new Outcome(loadByOrderNo(rec.getResultJson(), true), true);
            }
            // 状态 0 说明另一个请求正在处理同一个 requestId
            throw new BizException(ResultCode.REPEAT_SUBMIT);
        }

        // 自提点校验
        PickupPointPO point = pointMapper.selectById(dto.getPointId());
        if (point == null || point.getStatus() == null || point.getStatus() == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "自提点不存在或已停用");
        }

        // 一次批量查完所有 SKU：多件商品时不再 N 次 selectById
        List<Long> skuIds = items.stream().map(CreateOrderItemDTO::getSkuId).distinct().toList();
        Map<Long, ProductSkuPO> skuMap = new HashMap<>();
        skuMapper.selectBatchIds(skuIds).forEach(s -> skuMap.put(s.getId(), s));

        List<ProductSkuPO> skus = new ArrayList<>(items.size());
        long total = 0;
        for (CreateOrderItemDTO it : items) {
            ProductSkuPO sku = skuMap.get(it.getSkuId());
            if (sku == null || sku.getStatus() == null || sku.getStatus() != 1) {
                throw new BizException(ResultCode.NOT_FOUND, "商品不存在或已下架: " + it.getSkuId());
            }
            skus.add(sku);
            total += sku.getPriceCent() * it.getQuantity();
        }

        String orderNo = generateOrderNo();
        SaleOrderPO order = new SaleOrderPO();
        order.setOrderNo(orderNo);
        order.setUserId(userId);
        order.setPointId(dto.getPointId());
        order.setSalesDate(salesDate);
        order.setStatus("PENDING_PAY");
        order.setItemAmountCent(total);
        order.setPayAmountCent(total);
        order.setRefundAmountCent(0L);
        order.setExpireTime(LocalDateTime.now().plusMinutes(payTimeoutMinutes));
        order.setRemark(dto.getRemark() == null ? "" : dto.getRemark());
        order.setIdempotentKey(dto.getRequestId());
        order.setVersion(0);
        orderMapper.insert(order);

        // 订单行 + DB 库存流水
        for (int i = 0; i < items.size(); i++) {
            CreateOrderItemDTO it = items.get(i);
            ProductSkuPO sku = skus.get(i);

            SaleOrderItemPO line = new SaleOrderItemPO();
            line.setOrderId(order.getId());
            line.setSkuId(sku.getId());
            line.setSkuName(sku.getName());
            line.setUnitPriceCent(sku.getPriceCent());
            line.setQuantity(it.getQuantity());
            line.setEstWeightG(sku.getEstWeightG() * it.getQuantity());
            line.setItemAmountCent(sku.getPriceCent() * it.getQuantity());
            line.setRefundCent(0L);
            line.setStatus("NORMAL");
            itemMapper.insert(line);

            stockService.reserveInDb(salesDate, sku.getId(), it.getQuantity(), order.getId(), orderNo,
                    line.getId());
        }

        // 初始状态也留痕：以后排查"这单什么时候建的、什么时候付的"有据可查
        orderLogService.record(order.getId(), "NONE", OrderStatus.PENDING_PAY, "USER", "创建订单");

        idempotentService.markSuccess(IdempotentService.BIZ_ORDER, dto.getRequestId(), orderNo);
        log.info("下单成功 orderNo={} userId={} amount={} 行数={}", orderNo, userId, total, items.size());
        return new Outcome(CreateOrderVO.builder()
                .orderNo(orderNo)
                .salesDate(salesDate)
                .payAmountCent(total)
                .status("PENDING_PAY")
                .expireTime(order.getExpireTime())
                .repeated(false)
                .build(), false);
    }

    /** 我的订单列表（最多 100 条，正式项目接分页插件） */
    public List<OrderListItemVO> list(Long userId, String status) {
        boolean hasStatus = status != null && !status.isBlank();
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getUserId, userId)
                .eq(hasStatus, SaleOrderPO::getStatus, status)
                .orderByDesc(SaleOrderPO::getId)
                .last("limit 100"));
        return orders.stream().map(o -> {
            OrderListItemVO vo = new OrderListItemVO();
            vo.setOrderNo(o.getOrderNo());
            vo.setStatus(o.getStatus());
            vo.setSalesDate(o.getSalesDate());
            vo.setPayAmountCent(o.getPayAmountCent());
            vo.setRefundAmountCent(o.getRefundAmountCent());
            vo.setExpireTime(o.getExpireTime());
            vo.setCreatedAt(o.getCreatedAt());
            return vo;
        }).toList();
    }

    /** 订单详情：主单 + 行（行里带预估/实际重量，后面称重会用上） */
    public OrderDetailVO detail(Long userId, String orderNo) {
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo));
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }
        OrderDetailVO vo = new OrderDetailVO();
        vo.setOrderNo(order.getOrderNo());
        vo.setStatus(order.getStatus());
        vo.setStatusCn(OrderStatus.chinese(order.getStatus()));
        vo.setSalesDate(order.getSalesDate());
        vo.setPointId(order.getPointId());
        vo.setPayAmountCent(order.getPayAmountCent());
        vo.setRefundAmountCent(order.getRefundAmountCent());
        vo.setPayTime(order.getPayTime());
        vo.setExpireTime(order.getExpireTime());
        vo.setCreatedAt(order.getCreatedAt());

        List<SaleOrderItemPO> lines = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getOrderId, order.getId()));
        // 替换过的行要把"换成了什么"带给用户端，否则用户只看到原来的商品名
        java.util.Set<Long> subIds = lines.stream().map(SaleOrderItemPO::getSubstituteSkuId)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        java.util.Map<Long, String> subNames = subIds.isEmpty() ? java.util.Map.of()
                : skuMapper.selectBatchIds(subIds).stream()
                .collect(java.util.stream.Collectors.toMap(ProductSkuPO::getId, ProductSkuPO::getName));
        vo.setItems(lines.stream().map(l -> {
            OrderDetailVO.ItemVO item = new OrderDetailVO.ItemVO();
            item.setId(l.getId());
            item.setSkuId(l.getSkuId());
            item.setSkuName(l.getSkuName());
            item.setUnitPriceCent(l.getUnitPriceCent());
            item.setQuantity(l.getQuantity());
            item.setEstWeightG(l.getEstWeightG());
            item.setActualWeightG(l.getActualWeightG());
            item.setItemAmountCent(l.getItemAmountCent());
            item.setRefundCent(l.getRefundCent());
            item.setStatus(l.getStatus());
            item.setSubstituteSkuId(l.getSubstituteSkuId());
            item.setSubstituteName(l.getSubstituteSkuId() == null ? null
                    : subNames.getOrDefault(l.getSubstituteSkuId(), ""));
            return item;
        }).toList());
        return vo;
    }

    private ProductSkuPO requireSku(Long skuId) {
        ProductSkuPO sku = skuMapper.selectById(skuId);
        if (sku == null || sku.getStatus() == null || sku.getStatus() == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "商品不存在或已下架");
        }
        return sku;
    }

    private CreateOrderVO loadByOrderNo(String orderNo, boolean repeated) {
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo));
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }
        return CreateOrderVO.builder()
                .orderNo(order.getOrderNo())
                .salesDate(order.getSalesDate())
                .payAmountCent(order.getPayAmountCent())
                .status(order.getStatus())
                .expireTime(order.getExpireTime())
                .repeated(repeated)
                .build();
    }

    private String generateOrderNo() {
        return BizNoGenerator.next("FM");
    }

}
