package com.freshmart.controller;

import com.freshmart.common.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 健康检查：确认「应用 + 数据库 + Flyway 版本」都是通的。
 * <p>这是骨架阶段唯一的接口，用来验证环境；后面每个阶段都会加真实业务接口。
 */
@Tag(name = "00-系统", description = "健康检查")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    @Operation(summary = "健康检查", description = "返回数据库连通性、表数量、已执行的 Flyway 版本")
    @GetMapping("/health")
    public Result<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("app", "fresh-mart");
        body.put("time", LocalDateTime.now().toString());

        Integer one = jdbcTemplate.queryForObject("select 1", Integer.class);
        body.put("db", (one != null && one == 1) ? "UP" : "DOWN");
        body.put("schema", jdbcTemplate.queryForObject("select database()", String.class));

        Integer tables = jdbcTemplate.queryForObject(
                "select count(*) from information_schema.tables where table_schema = database()",
                Integer.class);
        body.put("tables", tables);

        List<Map<String, Object>> migrations = jdbcTemplate.queryForList(
                "select version, description, success, installed_on "
                        + "from flyway_schema_history order by installed_rank");
        body.put("migrations", migrations);
        return Result.ok(body);
    }
}
