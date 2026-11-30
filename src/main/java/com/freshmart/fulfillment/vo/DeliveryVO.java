package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class DeliveryVO {

    private Long id;
    private String deliveryNo;
    private Long batchId;
    private Long pointId;
    private String pointName;
    private String driverName;
    private String driverPhone;
    private String status;
    private LocalDateTime planArriveAt;
    private LocalDateTime arrivedAt;
    private LocalDateTime signedAt;
    private Integer orderCount;
}
