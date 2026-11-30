package com.freshmart.fulfillment.vo;

import lombok.Data;

import java.time.LocalDate;

@Data
public class PurchaseOrderVO {

    private Long id;
    private String poNo;
    private LocalDate salesDate;
    private Long supplierId;
    private String supplierName;
    private String status;
    private Long totalAmountCent;
    private Integer itemCount;
}
