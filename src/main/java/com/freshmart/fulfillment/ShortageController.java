package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SubstituteMapper;
import com.freshmart.trade.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 缺货待处理（用户端）：用户可以自己选「换货 / 明天补发 / 退款」。
 *
 * <p>之前只有运营在后台代确认，用户端什么都看不到。现在把选择权交回用户，
 * 并且给一个截止时间——到点还没选，系统自动按缺货退款（{@code SubstituteTimeoutJob} 兜底），
 * 免得钱和货一直悬着。
 */
@Slf4j
@Tag(name = "13-缺货待处理", description = "用户自己选：换货 / 明天补发 / 退款")
@RestController
@RequestMapping("/api/c/shortage")
@RequiredArgsConstructor
public class ShortageController {

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final SubstituteMapper substituteMapper;
    private final SubstituteService substituteService;
    private final ReshipService reshipService;
    private final com.freshmart.mapper.ProductSkuMapper skuMapper;

    @Value("${business.substitute-timeout-minutes:120}")
    private int timeoutMinutes;

    @Operation(summary = "我的待处理缺货", description = "含可换的候选商品、可选件数、截止时间")
    @GetMapping
    public Result<List<Map<String, Object>>> mine() {
        Long userId = CurrentUser.id();
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getUserId, userId)
                .in(SaleOrderPO::getStatus, List.of(OrderStatus.PAID, OrderStatus.SORTING)));
        if (orders.isEmpty()) {
            return Result.ok(List.of());
        }
        Map<Long, SaleOrderPO> orderById = new LinkedHashMap<>();
        orders.forEach(o -> orderById.put(o.getId(), o));

        List<SaleOrderItemPO> items = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .in(SaleOrderItemPO::getOrderId, orderById.keySet())
                .in(SaleOrderItemPO::getStatus, List.of(SubstituteService.PENDING, ReshipService.RESHIPPED))
                .orderByAsc(SaleOrderItemPO::getId));

        List<Map<String, Object>> rows = new ArrayList<>();
        // 候选查询要的是「原商品的 SPU」，不是 SKU，先把 SKU 批量取出来
        Map<Long, com.freshmart.domain.po.ProductSkuPO> skus = new LinkedHashMap<>();
        if (!items.isEmpty()) {
            skuMapper.selectBatchIds(items.stream().map(SaleOrderItemPO::getSkuId).distinct().toList())
                    .forEach(s -> skus.put(s.getId(), s));
        }
        for (SaleOrderItemPO item : items) {
            SaleOrderPO order = orderById.get(item.getOrderId());
            var sku = skus.get(item.getSkuId());
            Map<String, Object> row = new LinkedHashMap<>();
            boolean reshipped = ReshipService.RESHIPPED.equals(item.getStatus());
            row.put("itemId", item.getId());
            row.put("orderNo", order.getOrderNo());
            row.put("salesDate", order.getSalesDate().toString());
            row.put("skuName", item.getSkuName());
            row.put("quantity", item.getQuantity());
            row.put("unitPriceCent", item.getUnitPriceCent());
            row.put("amountCent", item.getItemAmountCent());
            // 补发中的行：只能"取消补发"，不能再换货/退款（钱在原单上，要退也得先作废补发单）
            row.put("reshipped", reshipped);
            row.put("canReship", !reshipped && (item.getReshipCount() == null || item.getReshipCount() < 1));
            // 截止时间：最后一次状态变更 + 超时阈值；到点没选会被自动退款
            LocalDateTime deadline = (item.getUpdatedAt() == null ? LocalDateTime.now() : item.getUpdatedAt())
                    .plusMinutes(timeoutMinutes);
            row.put("deadline", deadline.toString());
            row.put("candidates", sku == null ? List.of()
                    : substituteMapper.findCandidates(sku.getSpuId(), item.getSkuId(),
                    item.getUnitPriceCent(), item.getQuantity(), order.getSalesDate()));
            rows.add(row);
        }
        return Result.ok(rows);
    }

    @Operation(summary = "处理缺货", description = "choice=SUBSTITUTE 换货 / RESHIP 明天补发 / REFUND 退款")
    @PostMapping("/{itemId}/choose")
    public Result<Map<String, Object>> choose(@PathVariable Long itemId,
                                              @RequestParam String choice,
                                              @RequestParam(required = false) Long substituteSkuId,
                                              @RequestParam(required = false) Integer qty) {
        SaleOrderItemPO item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }
        SaleOrderPO order = orderMapper.selectById(item.getOrderId());
        if (order == null || !order.getUserId().equals(CurrentUser.id())) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }

        switch (choice == null ? "" : choice.toUpperCase()) {
            case "SUBSTITUTE" -> {
                if (substituteSkuId == null) {
                    throw new BizException(ResultCode.PARAM_INVALID, "换货需要指定换成哪个商品");
                }
                return Result.ok(substituteService.confirm(itemId, substituteSkuId, qty));
            }
            case "RESHIP" -> {
                return Result.ok(reshipService.reship(itemId));
            }
            case "CANCEL_RESHIP" -> {
                return Result.ok(reshipService.cancelReship(itemId));
            }
            case "REFUND" -> {
                return Result.ok(substituteService.giveUp(itemId));
            }
            default -> throw new BizException(ResultCode.PARAM_INVALID,
                    "choice 只能是 SUBSTITUTE / RESHIP / REFUND");
        }
    }
}
