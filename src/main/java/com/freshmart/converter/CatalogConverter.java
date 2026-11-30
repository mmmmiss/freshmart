package com.freshmart.converter;

import com.freshmart.domain.po.CategoryPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.vo.CategoryVO;
import com.freshmart.domain.vo.PointVO;

import java.util.List;

/**
 * 转换器：PO → VO。
 * <p>为什么不用 BeanUtils.copyProperties？字段少、显式赋值更安全，
 * 改字段名时编译期就报错，而不是运行时静默丢字段。
 */
public final class CatalogConverter {

    private CatalogConverter() {
    }

    public static CategoryVO toVO(CategoryPO po) {
        if (po == null) {
            return null;
        }
        CategoryVO vo = new CategoryVO();
        vo.setId(po.getId());
        vo.setParentId(po.getParentId());
        vo.setName(po.getName());
        vo.setSort(po.getSort());
        return vo;
    }

    public static List<CategoryVO> toCategoryVOList(List<CategoryPO> list) {
        return list.stream().map(CatalogConverter::toVO).toList();
    }

    public static PointVO toVO(PickupPointPO po) {
        if (po == null) {
            return null;
        }
        PointVO vo = new PointVO();
        vo.setId(po.getId());
        vo.setName(po.getName());
        vo.setCommunity(po.getCommunity());
        vo.setAddress(po.getAddress());
        vo.setLeaderName(po.getLeaderName());
        vo.setLeaderPhone(po.getLeaderPhone());
        vo.setOpenTime(po.getOpenTime());
        vo.setCloseTime(po.getCloseTime());
        return vo;
    }

    public static List<PointVO> toPointVOList(List<PickupPointPO> list) {
        return list.stream().map(CatalogConverter::toVO).toList();
    }
}
