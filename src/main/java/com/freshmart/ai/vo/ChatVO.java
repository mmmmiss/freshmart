package com.freshmart.ai.vo;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class ChatVO {

    private String reply;
    private String status;
    private long latencyMs;
}