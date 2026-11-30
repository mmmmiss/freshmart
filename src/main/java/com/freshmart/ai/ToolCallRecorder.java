package com.freshmart.ai;

import java.util.ArrayList;
import java.util.List;

/**
 * 记录一次对话里实际调用了哪些工具。
 *
 * <p>用途：评测时要判断「期望调用的工具到底有没有被调用」。
 * 只看回复文本会被骗——模型完全可以不查库、编一个像样的答案，关键词照样命中。
 *
 * <p>实现用 ThreadLocal：Spring AI 的工具调用在同一个线程里同步执行，
 * 一次请求一个线程，天然隔离，不需要额外的上下文传递。
 */
public final class ToolCallRecorder {

    private static final ThreadLocal<List<String>> CALLS = ThreadLocal.withInitial(ArrayList::new);

    private ToolCallRecorder() {
    }

    /** 开始一次请求：清掉上一轮残留 */
    public static void begin() {
        CALLS.set(new ArrayList<>());
    }

    public static void record(String tool) {
        CALLS.get().add(tool);
    }

    /** 结束一次请求，返回本轮调用过的工具名（按调用顺序，可重复） */
    public static List<String> end() {
        List<String> calls = CALLS.get();
        CALLS.remove();
        return calls == null ? List.of() : List.copyOf(calls);
    }
}
