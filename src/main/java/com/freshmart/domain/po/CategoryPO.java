package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 类目
 * <p>表：category
 */
@Data
@TableName("category")
public class CategoryPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 0=一级类目 */
    private Long parentId;

    private String name;

    private Integer sort;

    private Integer status;

    private LocalDateTime createdAt;

}
