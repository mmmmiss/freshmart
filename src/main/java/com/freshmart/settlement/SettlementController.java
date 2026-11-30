package com.freshmart.settlement;

import com.freshmart.common.Result;
import com.freshmart.settlement.vo.SettlementVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Tag(name = "11-对账", description = "按履约日 × 自提点生成对账单，差额归因")
@RestController
@RequestMapping("/api/admin/settlements")
@RequiredArgsConstructor
public class SettlementController {

    private final SettlementService settlementService;
    /** 默认履约日跟下单用同一个日历，避免 23:00 前后对账口径差一天 */
    private final com.freshmart.trade.BusinessCalendar calendar;

    @Operation(summary = "生成对账", description = "应收/实收/应退 三数对齐，差额按订单归因；可重复执行覆盖")
    @PostMapping("/generate")
    public Result<Map<String, Integer>> generate(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        LocalDate date = salesDate == null ? calendar.salesDate() : salesDate;
        return Result.ok(Map.of("points", settlementService.generate(date)));
    }

    @Operation(summary = "对账单列表")
    @GetMapping
    public Result<List<SettlementVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        return Result.ok(settlementService.list(salesDate));
    }

    @Operation(summary = "对账详情", description = "含每笔订单的应收/实收/应退/差额与归因类型")
    @GetMapping("/{id}")
    public Result<SettlementVO> detail(@PathVariable Long id) {
        return Result.ok(settlementService.detail(id));
    }
    /**
     * 导出对账 CSV（Excel 可直接打开）。
     * <p>为什么用 BOM：不写 UTF-8 BOM 的话 Excel 打开中文是乱码，运营会以为系统坏了。
     */
    @Operation(summary = "导出对账 CSV", description = "按履约日导出对账单明细，可直接用 Excel 打开")
    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    public org.springframework.http.ResponseEntity<byte[]> export(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        LocalDate date = salesDate == null ? calendar.salesDate() : salesDate;
        StringBuilder sb = new StringBuilder();
        sb.append("对账单,履约日,自提点,订单号,应收(分),实收(分),应退(分),差额(分),归因\n");
        for (SettlementVO s : settlementService.list(date)) {
            SettlementVO detail = settlementService.detail(s.getId());
            if (detail.getItems() == null || detail.getItems().isEmpty()) {
                continue;
            }
            for (SettlementVO.ItemVO i : detail.getItems()) {
                sb.append(csv(s.getSettlementNo())).append(',')
                        .append(date).append(',')
                        .append(csv(detail.getPointName())).append(',')
                        .append(csv(i.getOrderNo())).append(',')
                        .append(i.getOrderAmountCent()).append(',')
                        .append(i.getPaidAmountCent()).append(',')
                        .append(i.getRefundAmountCent()).append(',')
                        .append(i.getDiffCent()).append(',')
                        .append(csv(i.getDiffType())).append('\n');
            }
        }
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] body = sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] out = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, out, 0, bom.length);
        System.arraycopy(body, 0, out, bom.length, body.length);
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=settlement-" + date + ".csv")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(out);
    }

    /** CSV 字段转义：逗号和引号都要处理，否则订单号里带逗号会把列错位 */
    private String csv(String v) {
        if (v == null) {
            return "";
        }
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }
}