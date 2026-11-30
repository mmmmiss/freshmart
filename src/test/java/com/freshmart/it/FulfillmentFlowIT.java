package com.freshmart.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端冒烟：一条用例跑完「下单 → 支付 → 截单 → 到货 → 分拣称重 → 配送 → 自提 → 对账」。
 *
 * <p>为什么要有这条：46 个单元测试都是纯函数，不碰数据库、不碰 Spring。
 * 改错一个状态机枚举、一条 SQL 的 where 条件、一个 @Transactional，单测照样全绿，
 * 到演示现场才发现断链。这条用例就是用来兜住"改一处崩全链"的。
 *
 * <p>怎么跑（默认不跑，因为它需要本机 MySQL + Redis）：
 * <pre>
 *   mvn test -Dgroups=integration -Dtest=FulfillmentFlowIT
 * </pre>
 *
 * <p>测试库是新建的 {@code fresh_mart_it}（每次先 DROP 再 CREATE），Redis 用 db 8，
 * 不碰演示库和演示缓存。AI 用 {@code demo-not-configured} 这个"占位 key"：
 * {@code KnowledgeService.isAiConfigured()} 会识别出它不是真 key 直接跳过灌向量，
 * 否则启动时会对 embedding 接口重试十几次（Spring AI 默认重试策略），测试要卡好几分钟。
 */
@Tag("integration")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/fresh_mart_it"
                + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                + "&allowPublicKeyRetrieval=true&useSSL=false",
        "spring.data.redis.database=8",
        "spring.ai.openai.api-key=demo-not-configured",
        "spring.ai.openai.base-url=http://127.0.0.1:1",
        "spring.ai.retry.max-attempts=1",
        "business.ai-vector-file=./target/it/ai-vectors.json",
})
@AutoConfigureMockMvc
class FulfillmentFlowIT {

    private static final String ADMIN_PHONE = "13800000001"; // V18 里是 ADMIN
    private static final String USER_PHONE = "13800000002";  // 普通用户

    /** 在 Spring 上下文创建之前把库清空：静态块在类加载时执行，早于 SpringExtension 启动容器 */
    static {
        String rootUrl = "jdbc:mysql://127.0.0.1:3306/?allowPublicKeyRetrieval=true&useSSL=false";
        try (Connection c = DriverManager.getConnection(rootUrl, "root", "1234");
             Statement st = c.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS fresh_mart_it");
            st.execute("CREATE DATABASE fresh_mart_it DEFAULT CHARACTER SET utf8mb4 "
                    + "COLLATE utf8mb4_general_ci");
        } catch (Exception e) {
            throw new IllegalStateException(
                    "集成测试需要本机 MySQL（root/1234），启动失败：" + e.getMessage(), e);
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("下单到对账：一条链路跑通，且对账差额为 0")
    void mainFlow() throws Exception {
        flushRedis();

        String adminToken = login(ADMIN_PHONE);
        String userToken = login(USER_PHONE);

        // ---------- 0. 鉴权：普通用户不能调运营接口 ----------
        mvc.perform(MockMvcRequestBuilders.get("/api/admin/orders")
                        .header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // ---------- 1. 选品 + 下单 ----------
        JsonNode products = get("/api/c/products", userToken);
        JsonNode sku = null;
        for (JsonNode p : products) {
            if (p.path("availableQty").asInt() >= 2) {
                sku = p;
                break;
            }
        }
        assertThat(sku).as("当天要有可售商品（StockInitJob 启动时补的库存）").isNotNull();
        long skuId = sku.path("skuId").asLong();
        int qty = 2;

        JsonNode points = get("/api/c/points", userToken);
        long pointId = points.get(0).path("id").asLong();

        String requestId = "it-" + System.nanoTime();
        JsonNode created = post("/api/c/orders", userToken, Map.of(
                "pointId", pointId,
                "requestId", requestId,
                "items", List.of(Map.of("skuId", skuId, "quantity", qty))));
        String orderNo = created.path("orderNo").asText();
        assertThat(orderNo).isNotBlank();

        // 幂等：同一个 requestId 再提交一次，必须拿到同一张单
        JsonNode again = post("/api/c/orders", userToken, Map.of(
                "pointId", pointId,
                "requestId", requestId,
                "items", List.of(Map.of("skuId", skuId, "quantity", qty))));
        assertThat(again.path("orderNo").asText()).isEqualTo(orderNo);

        // ---------- 2. 支付 ----------
        JsonNode pay = post("/api/c/pay/" + orderNo, userToken, Map.of());
        String payNo = pay.path("payNo").asText();
        post("/api/c/pay/callback/mock", userToken,
                Map.of("payNo", payNo, "tradeNo", "txn-it-1"));
        JsonNode detail = get("/api/c/orders/" + orderNo, userToken);
        assertThat(detail.path("status").asText()).isEqualTo("PAID");
        String salesDate = detail.path("salesDate").asText();

        // ---------- 3. 截单（23:00 的定时任务，这里手动触发） ----------
        post("/api/admin/batches/close?salesDate=" + salesDate, adminToken, Map.of());

        // ---------- 4. 到货验收：按采购单全额到货 ----------
        JsonNode pos = get("/api/admin/purchase-orders?salesDate=" + salesDate, adminToken);
        assertThat(pos.size()).as("截单后应该生成采购单").isGreaterThan(0);
        for (JsonNode po : pos) {
            JsonNode inbound = post("/api/admin/inbound?poId=" + po.path("id").asLong(),
                    adminToken, Map.of());
            long inboundId = inbound.path("id").asLong();
            JsonNode inboundDetail = get("/api/admin/inbound/" + inboundId, adminToken);
            List<Map<String, Object>> items = new ArrayList<>();
            for (JsonNode it : inboundDetail.path("items")) {
                items.add(Map.of(
                        "skuId", it.path("skuId").asLong(),
                        "actualQty", it.path("expectQty").asInt()));
            }
            post("/api/admin/inbound/" + inboundId + "/receive", adminToken, Map.of("items", items));
        }

        // ---------- 5. 分拣称重：按标称重量称（差异 0，不触发退款） ----------
        JsonNode batches = get("/api/admin/batches?salesDate=" + salesDate, adminToken);
        long batchId = 0;
        for (JsonNode b : batches) {
            if (b.path("pointId").asLong() == pointId) {
                batchId = b.path("id").asLong();
            }
        }
        assertThat(batchId).as("截单后应有本自提点的批次").isNotZero();

        post("/api/admin/sorting/generate?batchId=" + batchId, adminToken, Map.of());
        JsonNode tasks = get("/api/admin/sorting/tasks?batchId=" + batchId, adminToken);
        assertThat(tasks.size()).as("每个订单行一个分拣任务").isGreaterThan(0);
        for (JsonNode t : tasks) {
            if (!orderNo.equals(t.path("orderNo").asText())) {
                continue;
            }
            post("/api/admin/sorting/tasks/" + t.path("id").asLong() + "/weigh", adminToken,
                    Map.of("actualWeightG", t.path("estWeightG").asInt()));
        }

        // ---------- 6. 配送：派单 → 发车 → 到达 ----------
        JsonNode delivery = post("/api/admin/deliveries?batchId=" + batchId, adminToken, Map.of());
        long deliveryId = delivery.path("id").asLong();
        post("/api/admin/deliveries/" + deliveryId + "/assign", adminToken,
                Map.of("driverName", "张师傅", "driverPhone", "13900001111"));
        post("/api/admin/deliveries/" + deliveryId + "/depart", adminToken, Map.of());
        post("/api/admin/deliveries/" + deliveryId + "/arrive", adminToken, Map.of());

        detail = get("/api/c/orders/" + orderNo, userToken);
        assertThat(detail.path("status").asText()).isEqualTo("ARRIVED");

        // ---------- 7. 自提核销 ----------
        JsonNode code = get("/api/c/orders/" + orderNo + "/pickup-code", userToken);
        post("/api/admin/pickup/verify", adminToken,
                Map.of("orderNo", orderNo, "code", code.path("code").asText()));
        detail = get("/api/c/orders/" + orderNo, userToken);
        assertThat(detail.path("status").asText()).isEqualTo("COMPLETED");

        // ---------- 8. 对账：应收 = 实收，无退款，差额必须是 0 ----------
        post("/api/admin/settlements/generate?salesDate=" + salesDate, adminToken, Map.of());
        JsonNode settlements = get("/api/admin/settlements?salesDate=" + salesDate, adminToken);
        JsonNode ours = null;
        for (JsonNode s : settlements) {
            if (s.path("pointId").asLong() == pointId) {
                ours = s;
            }
        }
        assertThat(ours).as("应有本自提点的对账单").isNotNull();
        assertThat(ours.path("diffCent").asLong()).as("对账差额").isZero();
        assertThat(ours.path("orderAmountCent").asLong())
                .as("应收").isEqualTo(ours.path("paidAmountCent").asLong());

        // ---------- 9. 售后额度：两张 500 的申请不能都通过（实付 798） ----------
        JsonNode claim1 = post("/api/c/after-sales", userToken, Map.of(
                "orderNo", orderNo, "type", "QUALITY", "reason", "草莓压坏一半", "amountCent", 500));
        String as1 = claim1.path("asNo").asText();
        assertThat(as1).isNotBlank();

        // 第二张（不同原因 → 不同幂等键）应被额度挡住：500 + 500 > 798
        JsonNode over = postRaw("/api/c/after-sales", userToken, Map.of(
                "orderNo", orderNo, "type", "REFUND", "reason", "少送了一件", "amountCent", 500));
        assertThat(over.path("code").asInt()).as("超额申请必须被拒").isNotEqualTo(0);
        assertThat(over.path("message").asText()).contains("可退额度");

        // 剩余额度 298 可以申请
        JsonNode claim2 = post("/api/c/after-sales", userToken, Map.of(
                "orderNo", orderNo, "type", "REFUND", "reason", "再退一点", "amountCent", 298));
        assertThat(claim2.path("asNo").asText()).isNotBlank();

        // 运营通过第一张 → 生成退款单（INIT），钱算"已承诺"
        long as1Id = findAfterSaleId(adminToken, as1);
        post("/api/admin/after-sales/" + as1Id + "/audit?approved=true&remark=ok", adminToken, Map.of());
        JsonNode afterAudit = postRaw("/api/c/after-sales", userToken, Map.of(
                "orderNo", orderNo, "type", "QUALITY", "reason", "再试一次", "amountCent", 1));
        assertThat(afterAudit.path("code").asInt()).as("已退 500 + 在审 298，额度已用尽").isNotEqualTo(0);

        // ---------- 10. 关单释放：重复触发不能重复释放，且每行一条流水 ----------
        long reservedBefore = reservedQty(salesDate, skuId);
        String rid2 = "it-expire-" + System.nanoTime();
        JsonNode unpaid = post("/api/c/orders", userToken, Map.of(
                "pointId", pointId,
                "requestId", rid2,
                "items", List.of(Map.of("skuId", skuId, "quantity", 1),
                        Map.of("skuId", skuId, "quantity", 2))));
        String unpaidNo = unpaid.path("orderNo").asText();
        assertThat(reservedQty(salesDate, skuId)).isEqualTo(reservedBefore + 3);

        // 把它推到已过期，然后连点两次关单任务
        jdbc.update("UPDATE fresh_mart_it.sale_order SET expire_time = ? WHERE order_no = ?",
                LocalDateTime.now().minusMinutes(5), unpaidNo);
        post("/api/admin/jobs/close-expired", adminToken, Map.of());
        post("/api/admin/jobs/close-expired", adminToken, Map.of());

        assertThat(reservedQty(salesDate, skuId)).as("预占必须回到关单前，不能多退也不能少退")
                .isEqualTo(reservedBefore);
        int lines = jdbc.queryForObject(
                "SELECT COUNT(*) FROM sale_order_item WHERE order_id = "
                        + "(SELECT id FROM sale_order WHERE order_no = ?)", Integer.class, unpaidNo);
        Integer logs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM stock_reserve_log WHERE change_type = 'RELEASE' AND idem_key LIKE ?",
                Integer.class, unpaidNo + ":%");
        assertThat(logs).as("每行一条释放流水（按订单行做幂等键，不是按 SKU）").isEqualTo(lines);
    }

    private long reservedQty(String salesDate, long skuId) {
        Integer v = jdbc.queryForObject(
                "SELECT reserved_qty FROM stock_sku WHERE sales_date = ? AND sku_id = ?",
                Integer.class, LocalDate.parse(salesDate), skuId);
        return v == null ? 0 : v;
    }

    private long findAfterSaleId(String adminToken, String asNo) throws Exception {
        JsonNode list = get("/api/admin/after-sales", adminToken);
        for (JsonNode row : list) {
            if (asNo.equals(row.path("asNo").asText())) {
                return row.path("id").asLong();
            }
        }
        throw new AssertionError("没找到售后单 " + asNo);
    }

    // ------------------------------------------------------------------
    // 小工具：所有请求都走 MockMvc（连带 Spring Security 过滤器链，鉴权也一起测了）
    // ------------------------------------------------------------------

    private void flushRedis() {
        redis.execute((RedisCallback<Object>) conn -> {
            conn.serverCommands().flushDb();
            return null;
        });
    }

    private String login(String phone) throws Exception {
        JsonNode data = post("/api/c/auth/login", null,
                Map.of("phone", phone, "password", "123456"));
        assertThat(data.path("token").asText()).isNotBlank();
        return data.path("token").asText();
    }

    /** 自己的 get/post 和 MockMvc 的静态 get/post 同名，这里显式写全名避免解析到自身 */
    private JsonNode get(String path, String token) throws Exception {
        var req = MockMvcRequestBuilders.get(path);
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return data(mvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    private JsonNode post(String path, String token, Object body) throws Exception {
        var req = MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body == null ? Map.of() : body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        return data(mvc.perform(req).andExpect(status().isOk()).andReturn());
    }

    /** 不校验 code 的 POST：用来断言"必须失败"的请求（超额申请、重复提交） */
    private JsonNode postRaw(String path, String token, Object body) throws Exception {
        var req = MockMvcRequestBuilders.post(path).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body == null ? Map.of() : body));
        if (token != null) {
            req = req.header("Authorization", "Bearer " + token);
        }
        MvcResult result = mvc.perform(req).andReturn();
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** 统一拆 Result 信封：code 必须是 0，否则把 message 原样抛出来，失败原因一眼能看到 */
    private JsonNode data(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode node = json.readTree(body);
        int code = node.path("code").asInt(-1);
        if (code != 0) {
            throw new AssertionError("接口返回失败：" + body);
        }
        return node.path("data");
    }

    /** 保留：以后要断言"数据里有什么"时省得再写一遍类型转换 */
    @SuppressWarnings("unused")
    private Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
