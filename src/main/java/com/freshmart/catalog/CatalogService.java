package com.freshmart.catalog;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.converter.CatalogConverter;
import com.freshmart.domain.po.CategoryPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.vo.CategoryVO;
import com.freshmart.domain.vo.PointVO;
import com.freshmart.domain.vo.ProductItemVO;
import com.freshmart.mapper.CategoryMapper;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.ProductQueryMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CatalogService {

    private final ProductQueryMapper productQueryMapper;
    private final CategoryMapper categoryMapper;
    private final PickupPointMapper pickupPointMapper;

    /** 商品列表：跨表查询直接返回 VO（查询结果本身就是为展示而设计的） */
    public List<ProductItemVO> listProducts(LocalDate salesDate, Long categoryId) {
        return productQueryMapper.listProducts(salesDate, categoryId);
    }

    public List<CategoryVO> listCategories() {
        List<CategoryPO> list = categoryMapper.selectList(Wrappers.<CategoryPO>lambdaQuery()
                .eq(CategoryPO::getStatus, 1)
                .orderByAsc(CategoryPO::getSort));
        return CatalogConverter.toCategoryVOList(list);
    }

    public List<PointVO> listPoints() {
        List<PickupPointPO> list = pickupPointMapper.selectList(Wrappers.<PickupPointPO>lambdaQuery()
                .eq(PickupPointPO::getStatus, 1)
                .orderByAsc(PickupPointPO::getId));
        return CatalogConverter.toPointVOList(list);
    }
}
