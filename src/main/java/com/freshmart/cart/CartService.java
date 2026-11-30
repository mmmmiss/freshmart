package com.freshmart.cart;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.cart.dto.CartAddDTO;
import com.freshmart.cart.vo.CartItemVO;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.CartItemPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.mapper.CartItemMapper;
import com.freshmart.mapper.CartQueryMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.trade.BusinessCalendar;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CartService {

    private static final int MAX_QTY = 99;

    private final CartItemMapper cartItemMapper;
    private final CartQueryMapper cartQueryMapper;
    private final ProductSkuMapper skuMapper;
    private final BusinessCalendar calendar;

    /** 加购：同一 SKU 累加数量（(user_id, sku_id) 唯一键兜底） */
    @Transactional
    public void add(Long userId, CartAddDTO dto) {
        ProductSkuPO sku = skuMapper.selectById(dto.getSkuId());
        if (sku == null || sku.getStatus() == null || sku.getStatus() == 0) {
            throw new BizException(ResultCode.NOT_FOUND, "商品不存在或已下架");
        }

        CartItemPO exist = findOne(userId, dto.getSkuId());
        if (exist == null) {
            CartItemPO po = new CartItemPO();
            po.setUserId(userId);
            po.setSkuId(dto.getSkuId());
            po.setQuantity(Math.min(dto.getQuantity(), MAX_QTY));
            cartItemMapper.insert(po);
            return;
        }
        int newQty = Math.min(exist.getQuantity() + dto.getQuantity(), MAX_QTY);
        exist.setQuantity(newQty);
        cartItemMapper.updateById(exist);
    }

    public List<CartItemVO> list(Long userId) {
        return cartQueryMapper.listByUser(userId, calendar.salesDate());
    }

    @Transactional
    public void updateQuantity(Long userId, Long skuId, int quantity) {
        if (quantity <= 0) {
            remove(userId, skuId);
            return;
        }
        CartItemPO exist = findOne(userId, skuId);
        if (exist == null) {
            throw new BizException(ResultCode.NOT_FOUND, "购物车里没有该商品");
        }
        exist.setQuantity(Math.min(quantity, MAX_QTY));
        cartItemMapper.updateById(exist);
    }

    @Transactional
    public void remove(Long userId, Long skuId) {
        cartItemMapper.delete(Wrappers.<CartItemPO>lambdaQuery()
                .eq(CartItemPO::getUserId, userId)
                .eq(CartItemPO::getSkuId, skuId));
    }

    private CartItemPO findOne(Long userId, Long skuId) {
        return cartItemMapper.selectOne(Wrappers.<CartItemPO>lambdaQuery()
                .eq(CartItemPO::getUserId, userId)
                .eq(CartItemPO::getSkuId, skuId));
    }
}
