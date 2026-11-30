package com.freshmart.admin;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.OrderStatusLogPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SysUserPO;
import com.freshmart.fulfillment.vo.AdminOrderVO;
import com.freshmart.mapper.OrderStatusLogMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SysUserMapper;
import com.freshmart.trade.BusinessCalendar;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 运营台的订单查询：看的是"所有人"的订单，带购买人和自提点。
 *
 * <p>为什么用户端接口不能凑合用：{@code /api/c/orders} 只返回当前登录用户自己的单，
 * 字段也只有金额和状态。运营要做的是"按自提点/履约日盘一遍货"，必须知道
 * 这单是谁买的、送到哪个点、每行有没有缺货/称重退款。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminOrderQueryService {

    private static final int MAX_ROWS = 300;

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final ProductSkuMapper skuMapper;
    private final SysUserMapper userMapper;
    private final PickupPointMapper pointMapper;
    private final OrderStatusLogMapper logMapper;
    private final BusinessCalendar calendar;

    public List<AdminOrderVO> list(LocalDate salesDate, Long pointId, String status) {
        LocalDate date = salesDate != null ? salesDate : calendar.salesDate();
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, date)
                .eq(pointId != null, SaleOrderPO::getPointId, pointId)
                .eq(status != null && !status.isBlank(), SaleOrderPO::getStatus, status)
                .orderByDesc(SaleOrderPO::getId)
                .last("limit " + MAX_ROWS));
        if (orders.isEmpty()) {
            return List.of();
        }

        Map<Long, SysUserPO> users = new HashMap<>();
        userMapper.selectBatchIds(orders.stream().map(SaleOrderPO::getUserId).distinct().toList())
                .forEach(u -> users.put(u.getId(), u));
        Map<Long, PickupPointPO> points = new HashMap<>();
        pointMapper.selectBatchIds(orders.stream().map(SaleOrderPO::getPointId).distinct().toList())
                .forEach(p -> points.put(p.getId(), p));

        List<Long> orderIds = orders.stream().map(SaleOrderPO::getId).toList();
        Map<Long, Long> itemCount = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                        .in(SaleOrderItemPO::getOrderId, orderIds))
                .stream().collect(Collectors.groupingBy(SaleOrderItemPO::getOrderId, Collectors.counting()));

        List<AdminOrderVO> result = new ArrayList<>(orders.size());
        for (SaleOrderPO o : orders) {
            AdminOrderVO vo = base(o, users.get(o.getUserId()), points.get(o.getPointId()));
            vo.setItemCount(itemCount.getOrDefault(o.getId(), 0L).intValue());
            result.add(vo);
        }
        return result;
    }

    public AdminOrderVO detail(String orderNo) {
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo));
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在: " + orderNo);
        }
        AdminOrderVO vo = base(order, userMapper.selectById(order.getUserId()),
                pointMapper.selectById(order.getPointId()));

        List<SaleOrderItemPO> items = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getOrderId, order.getId()));
        vo.setItemCount(items.size());
        // 替换过的行要显示"换成什么了"，否则运营看到商品名没变、金额变了会懵
        Map<Long, String> substituteNames = new HashMap<>();
        List<Long> subIds = items.stream().map(SaleOrderItemPO::getSubstituteSkuId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (!subIds.isEmpty()) {
            skuMapper.selectBatchIds(subIds).forEach(s -> substituteNames.put(s.getId(), s.getName()));
        }
        vo.setItems(items.stream().map(i -> {
            AdminOrderVO.ItemVO iv = new AdminOrderVO.ItemVO();
            iv.setId(i.getId());
            iv.setSkuName(i.getSkuName());
            iv.setQuantity(i.getQuantity());
            iv.setUnitPriceCent(i.getUnitPriceCent());
            iv.setItemAmountCent(i.getItemAmountCent());
            iv.setStatus(i.getStatus());
            iv.setStatusCn(itemStatusCn(i.getStatus()));
            iv.setEstWeightG(i.getEstWeightG());
            iv.setActualWeightG(i.getActualWeightG());
            iv.setRefundCent(i.getRefundCent());
            iv.setSubstituteSkuId(i.getSubstituteSkuId());
            iv.setSubstituteName(i.getSubstituteSkuId() == null ? null
                    : substituteNames.getOrDefault(i.getSubstituteSkuId(), ""));
            return iv;
        }).toList());

        vo.setLogs(logMapper.selectList(Wrappers.<OrderStatusLogPO>lambdaQuery()
                        .eq(OrderStatusLogPO::getOrderId, order.getId())
                        .orderByAsc(OrderStatusLogPO::getId))
                .stream().map(l -> {
                    AdminOrderVO.LogVO lv = new AdminOrderVO.LogVO();
                    lv.setFromStatus(OrderStatus.chinese(l.getFromStatus()));
                    lv.setToStatus(OrderStatus.chinese(l.getToStatus()));
                    lv.setOperator(l.getOperator());
                    lv.setRemark(l.getRemark());
                    lv.setCreatedAt(l.getCreatedAt());
                    return lv;
                }).toList());
        return vo;
    }

    private AdminOrderVO base(SaleOrderPO o, SysUserPO user, PickupPointPO point) {
        AdminOrderVO vo = new AdminOrderVO();
        vo.setId(o.getId());
        vo.setOrderNo(o.getOrderNo());
        vo.setStatus(o.getStatus());
        vo.setStatusCn(OrderStatus.chinese(o.getStatus()));
        vo.setSalesDate(o.getSalesDate());
        vo.setPointId(o.getPointId());
        vo.setPointName(point == null ? "" : point.getName());
        vo.setPointAddress(point == null ? "" : point.getAddress());
        vo.setUserId(o.getUserId());
        vo.setUserPhone(user == null ? "" : user.getPhone());
        vo.setUserNickname(user == null ? "" : user.getNickname());
        vo.setPayAmountCent(o.getPayAmountCent());
        vo.setRefundAmountCent(o.getRefundAmountCent());
        vo.setPayTime(o.getPayTime());
        vo.setCreatedAt(o.getCreatedAt());
        return vo;
    }
    /** 订单行状态中文 */
    private String itemStatusCn(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "SHORTAGE" -> "缺货";
            case "TO_SUBSTITUTE" -> "待替换";
            case "SUBSTITUTED" -> "已替换";
            case "NORMAL" -> "正常";
            default -> status;
        };
    }
}