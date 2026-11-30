package com.freshmart.common;

import lombok.Getter;

/**
 * 业务错误码。
 * <p>约定：0 = 成功；4xxxx = 客户端问题；5xxxx = 服务端/业务问题。
 * <p>不要用 HTTP 状态码表达业务含义，前端只认 code。
 */
@Getter
public enum ResultCode {

    SUCCESS(0, "成功"),

    PARAM_INVALID(40001, "参数校验失败"),
    UNAUTHORIZED(40100, "未登录或登录已过期"),
    FORBIDDEN(40300, "无权限"),
    NOT_FOUND(40400, "资源不存在"),
    REPEAT_SUBMIT(40900, "请勿重复提交"),
    CONFLICT(40901, "数据已变更，请刷新重试"),

    STOCK_NOT_ENOUGH(42001, "商品已售罄"),
    CUT_OFF(42002, "已过截单时间，无法下单"),
    ORDER_STATUS_ILLEGAL(42003, "订单状态不允许该操作"),
    IDEMPOTENT_REPLAY(42004, "重复请求，已返回首次结果"),

    BIZ_ERROR(50000, "业务处理失败"),
    SYSTEM_ERROR(50001, "系统繁忙，请稍后再试");

    private final int code;
    private final String message;

    ResultCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
