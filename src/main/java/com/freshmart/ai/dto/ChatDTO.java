package com.freshmart.ai.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ChatDTO {

    @NotBlank(message = "消息不能为空")
    private String content;
}