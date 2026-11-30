package com.freshmart.trade;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 预售日历：决定"现在下单，买的是哪一天的货"。
 * <p>规则（见 docs/01 §3）：当天 23:00 截单。
 * 23:00 前下单 → 买明天；23:00 之后 → 买后天。
 */
@Component
public class BusinessCalendar {

    private final LocalTime cutOff;

    public BusinessCalendar(@Value("${business.cut-off-time:23:00}") String cutOff) {
        this.cutOff = LocalTime.parse(cutOff);
    }

    /** 当前可下单的履约日 */
    public LocalDate salesDate() {
        LocalDate base = LocalDate.now();
        if (!LocalTime.now().isBefore(cutOff)) {
            base = base.plusDays(1);
        }
        return base.plusDays(1);
    }

    public LocalTime cutOff() {
        return cutOff;
    }
}
