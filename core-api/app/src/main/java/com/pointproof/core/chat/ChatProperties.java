package com.pointproof.core.chat;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * F6 chat. {@code aiServiceUrl} is where core-api asks the AI service for a turn. {@code dailyQuota} is messages per
 * user per day (UTC day, like the other daily limits). {@code monthlyCapUsd} is the same number the AI service stops
 * at (LLM_MONTHLY_CAP_USD): core uses it to switch chat down before the stop is reached (F6-S4).
 * {@code historyTurns} is how many earlier question-and-answer pairs go to the model with each question.
 */
@ConfigurationProperties("pointproof.chat")
public record ChatProperties(String aiServiceUrl, Integer dailyQuota, BigDecimal monthlyCapUsd, Integer historyTurns,
        Integer timeoutSeconds) {

    public ChatProperties {
        aiServiceUrl = aiServiceUrl == null || aiServiceUrl.isBlank() ? "http://localhost:8000"
                : aiServiceUrl.replaceAll("/+$", "");
        dailyQuota = dailyQuota == null ? 30 : dailyQuota;
        monthlyCapUsd = monthlyCapUsd == null ? new BigDecimal("10") : monthlyCapUsd;
        historyTurns = historyTurns == null ? 6 : historyTurns;
        timeoutSeconds = timeoutSeconds == null ? 60 : timeoutSeconds;
    }
}
