package com.freshmart.trade;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 请求内容摘要（指纹）——纯函数。
 *
 * <p>用途只有一个：判断「同一个 requestId 是不是同一次提交」。
 * 同一个 key 但摘要不同，说明前端复用了键或参数被篡改，必须拒绝，
 * 绝不能把上一单的结果返回给用户（否则用户以为下的是 A，实际拿到 B 的单）。
 *
 * <p>商品行先按 SKU 排序再拼接，所以 [{A,1},{B,2}] 与 [{B,2},{A,1}] 视为同一份内容。
 */
public final class RequestDigest {

    private static final int DIGEST_LEN = 32;

    public record Item(long skuId, int quantity) {
    }

    private RequestDigest() {
    }

    public static String of(long userId, long pointId, List<Item> items) {
        String joined = items.stream()
                .sorted(Comparator.comparingLong(Item::skuId))
                .map(i -> i.skuId() + "x" + i.quantity())
                .collect(Collectors.joining(","));
        String raw = "u:" + userId + "|p:" + pointId + "|i:" + joined;
        return sha256Hex(raw).substring(0, DIGEST_LEN);
    }

    public static String sha256Hex(String raw) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
