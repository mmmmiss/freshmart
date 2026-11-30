package com.freshmart.domain.vo;

import lombok.Data;

import java.time.LocalTime;

/** 自提点（VO） */
@Data
public class PointVO {

    private Long id;
    private String name;
    private String community;
    private String address;
    private String leaderName;
    private String leaderPhone;
    private LocalTime openTime;
    private LocalTime closeTime;
}
