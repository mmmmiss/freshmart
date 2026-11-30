package com.freshmart.cart;

import com.freshmart.cart.dto.CartAddDTO;
import com.freshmart.cart.dto.CartUpdateDTO;
import com.freshmart.cart.vo.CartItemVO;
import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "03-购物车", description = "加购、改数量、删除、查看")
@RestController
@RequestMapping("/api/c/cart")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;

    @Operation(summary = "购物车列表", description = "带当日可售量，售罄的会显示 availableQty=0")
    @GetMapping
    public Result<List<CartItemVO>> list() {
        return Result.ok(cartService.list(CurrentUser.id()));
    }

    @Operation(summary = "加购", description = "同一 SKU 重复加购是累加，不会产生多行")
    @PostMapping("/items")
    public Result<Void> add(@Valid @RequestBody CartAddDTO dto) {
        cartService.add(CurrentUser.id(), dto);
        return Result.ok();
    }

    @Operation(summary = "改数量", description = "数量传 0 等同于删除")
    @PutMapping("/items/{skuId}")
    public Result<Void> update(@PathVariable Long skuId, @Valid @RequestBody CartUpdateDTO dto) {
        cartService.updateQuantity(CurrentUser.id(), skuId, dto.getQuantity());
        return Result.ok();
    }

    @Operation(summary = "删除")
    @DeleteMapping("/items/{skuId}")
    public Result<Void> remove(@PathVariable Long skuId) {
        cartService.remove(CurrentUser.id(), skuId);
        return Result.ok();
    }
}
