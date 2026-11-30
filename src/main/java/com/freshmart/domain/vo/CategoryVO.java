package com.freshmart.domain.vo;

import lombok.Data;

/** 类目（VO 只给前端需要的字段，不暴露 status/created_at 这类内部字段） */
@Data
public class CategoryVO {

    private Long id;
    private Long parentId;
    private String name;
    private Integer sort;
}
