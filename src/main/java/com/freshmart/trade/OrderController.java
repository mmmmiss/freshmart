package com.freshmart.trade;

import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.trade.dto.CreateOrderDTO;
import com.freshmart.trade.vo.CreateOrderVO;
import com.freshmart.trade.vo.OrderDetailVO;
import com.freshmart.trade.vo.OrderListItemVO;
import com.freshmart.trade.vo.OrderPreviewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "04-订单", description = "下单预览、创建订单、我的订单")
@RestController
@RequestMapping("/api/c/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @Operation(summary = "下单预览", description = "算价 + 校验当日可售量，不落库、不占库存")
    @PostMapping("/preview")
    public Result<OrderPreviewVO> preview(@Valid @RequestBody CreateOrderDTO dto) {
        return Result.ok(orderService.preview(dto));
    }

    @Operation(summary = "创建订单",
            description = "幂等键 requestId 必传；同一 requestId 同参数返回首次订单，参数变了会被拒绝")
    @PostMapping
    public Result<CreateOrderVO> create(@Valid @RequestBody CreateOrderDTO dto) {
        return Result.ok(orderService.create(CurrentUser.id(), dto));
    }

    @Operation(summary = "我的订单", description = "status 可选：PENDING_PAY / PAID / CANCELLED ...")
    @GetMapping
    public Result<List<OrderListItemVO>> list(@RequestParam(required = false) String status) {
        return Result.ok(orderService.list(CurrentUser.id(), status));
    }

    @Operation(summary = "订单详情")
    @GetMapping("/{orderNo}")
    public Result<OrderDetailVO> detail(@PathVariable String orderNo) {
        return Result.ok(orderService.detail(CurrentUser.id(), orderNo));
    }
}
