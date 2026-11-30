package com.freshmart.trade;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 幂等摘要：用来判断「同一个 requestId 是不是同一次提交」。
 * 两个要求——同内容必须同摘要（否则重放会被误判成新请求），异内容必须不同摘要（否则会拿到别人的单）。
 */
class RequestDigestTest {

    @Test
    @DisplayName("商品行顺序不影响摘要，[A,B] 与 [B,A] 视为同一次提交")
    void itemOrderDoesNotMatter() {
        String a = RequestDigest.of(1L, 2L, List.of(
                new RequestDigest.Item(1001L, 1),
                new RequestDigest.Item(1002L, 2)));
        String b = RequestDigest.of(1L, 2L, List.of(
                new RequestDigest.Item(1002L, 2),
                new RequestDigest.Item(1001L, 1)));

        assertThat(a).isEqualTo(b);
    }

    @Test
    @DisplayName("数量变了 → 摘要必须变（否则同 key 会拿到上一单）")
    void quantityChangeDetected() {
        String a = RequestDigest.of(1L, 2L, List.of(new RequestDigest.Item(1001L, 1)));
        String b = RequestDigest.of(1L, 2L, List.of(new RequestDigest.Item(1001L, 2)));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("换自提点 → 摘要必须变")
    void pointChangeDetected() {
        String a = RequestDigest.of(1L, 2L, List.of(new RequestDigest.Item(1001L, 1)));
        String b = RequestDigest.of(1L, 3L, List.of(new RequestDigest.Item(1001L, 1)));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("换用户 → 摘要必须变")
    void userChangeDetected() {
        String a = RequestDigest.of(1L, 2L, List.of(new RequestDigest.Item(1001L, 1)));
        String b = RequestDigest.of(9L, 2L, List.of(new RequestDigest.Item(1001L, 1)));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("重复调用结果稳定，长度 32 位十六进制")
    void deterministicAndFixedLength() {
        List<RequestDigest.Item> items = List.of(new RequestDigest.Item(1001L, 3));

        String first = RequestDigest.of(7L, 8L, items);
        String second = RequestDigest.of(7L, 8L, items);

        assertThat(first).isEqualTo(second).hasSize(32).matches("[0-9a-f]{32}");
    }

    @Test
    @DisplayName("空商品行也能算出摘要（不抛异常）")
    void emptyItems() {
        assertThat(RequestDigest.of(1L, 2L, List.of())).hasSize(32);
    }

    @Test
    @DisplayName("SHA-256 实现与标准答案一致")
    void sha256KnownAnswer() {
        assertThat(RequestDigest.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}
