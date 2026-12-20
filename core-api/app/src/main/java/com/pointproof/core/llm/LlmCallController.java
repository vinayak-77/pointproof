package com.pointproof.core.llm;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Log of every LLM call with its cost, and the running total the AI service checks before spending (F2 D11). */
@RestController
@RequestMapping("/internal/llm-calls")
public class LlmCallController {

    private final JdbcClient jdbc;

    public LlmCallController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record LlmCall(Long jobId, @NotBlank @Pattern(regexp = "[a-z_]+") String purpose, @NotBlank String model,
            @Min(0) int inputTokens, @Min(0) int outputTokens, @Min(0) int cacheReadTokens,
            @Min(0) long costUsdMicros, @Min(0) int latencyMs, boolean cacheHit, String stopReason) {
    }

    public record Total(String purpose, long costUsdMicros, long calls) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public void log(@Valid @RequestBody LlmCall call) {
        jdbc.sql("""
                INSERT INTO llm_call (job_id, purpose, model, input_tokens, output_tokens, cache_read_tokens,
                                      cost_usd_micros, latency_ms, cache_hit, stop_reason)
                VALUES (:job, :purpose, :model, :in, :out, :cache, :cost, :latency, :hit, :stop)""")
                .param("job", call.jobId()).param("purpose", call.purpose()).param("model", call.model())
                .param("in", call.inputTokens()).param("out", call.outputTokens())
                .param("cache", call.cacheReadTokens()).param("cost", call.costUsdMicros())
                .param("latency", call.latencyMs()).param("hit", call.cacheHit()).param("stop", call.stopReason())
                .update();
    }

    /** All-time total for a purpose: the extraction budget is a lifetime limit, not a monthly one. */
    @GetMapping("/total")
    public Total total(@RequestParam String purpose) {
        return jdbc.sql("""
                SELECT :purpose AS purpose, coalesce(sum(cost_usd_micros), 0) AS cost_usd_micros, count(*) AS calls
                FROM llm_call WHERE purpose = :purpose""")
                .param("purpose", purpose).query(Total.class).single();
    }

    public record Month(String month, long costUsdMicros, long calls) {
    }

    /** R1-S2: every purpose's spend this calendar month (UTC, as the API bills), for the AI service's monthly stop. */
    @GetMapping("/month")
    public Month month() {
        return jdbc.sql("""
                SELECT to_char(date_trunc('month', now() AT TIME ZONE 'UTC'), 'YYYY-MM') AS month,
                       coalesce(sum(cost_usd_micros), 0) AS cost_usd_micros, count(*) AS calls
                FROM llm_call WHERE created_at >= date_trunc('month', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC'""")
                .query(Month.class).single();
    }
}
