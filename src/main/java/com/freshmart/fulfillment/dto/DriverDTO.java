package com.freshmart.fulfillment.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DriverDTO {

    @NotBlank(message = "司机姓名不能为空")
    private String driverName;

    @NotBlank(message = "司机电话不能为空")
    private String driverPhone;
}
