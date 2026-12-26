package com.pointproof.core.chat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * F6-S4 budget guard. Reads this UTC month's model spend (every purpose, from llm_call, the same sum the AI service's
 * monthly stop uses) and turns it into a level: below 70% chat is open; from 70% only invited beta testers may chat;
 * from 90% the Ask tab sends everyone to the best-card form, which needs no model; at 100% the AI service refuses
 * every model call anyway (R1 D3).
 */
@Component
public class ChatBudget {

    public enum Level { OPEN, BETA_ONLY, FORM_ONLY }

    private static final BigDecimal SEVENTY = new BigDecimal("0.70");
    private static final BigDecimal NINETY = new BigDecimal("0.90");

    private final JdbcClient jdbc;
    private final ChatProperties properties;

    public ChatBudget(JdbcClient jdbc, ChatProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public BigDecimal spentUsd() {
        long micros = jdbc.sql("""
                SELECT coalesce(sum(cost_usd_micros), 0) FROM llm_call
                WHERE created_at >= date_trunc('month', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC'""")
                .query(Long.class).single();
        return BigDecimal.valueOf(micros).movePointLeft(6);
    }

    public Level level() {
        return level(spentUsd(), properties.monthlyCapUsd());
    }

    static Level level(BigDecimal spent, BigDecimal cap) {
        if (cap.signum() <= 0) {
            return Level.FORM_ONLY;
        }
        BigDecimal share = spent.divide(cap, 4, RoundingMode.HALF_UP);
        if (share.compareTo(NINETY) >= 0) {
            return Level.FORM_ONLY;
        }
        return share.compareTo(SEVENTY) >= 0 ? Level.BETA_ONLY : Level.OPEN;
    }
}
