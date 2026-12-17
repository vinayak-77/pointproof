package com.pointproof.core.job;

import com.pointproof.core.card.Card;
import com.pointproof.core.card.CardRepository;
import com.pointproof.core.support.Json;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The dead-letter list: jobs that failed after their last attempt, and a retry button. */
@RestController
@RequestMapping("/admin/jobs")
public class AdminJobController {

    private final JobRepository jobs;
    private final JobLifecycleService lifecycle;
    private final CardRepository cards;
    private final Json json;

    public AdminJobController(JobRepository jobs, JobLifecycleService lifecycle, CardRepository cards, Json json) {
        this.jobs = jobs;
        this.lifecycle = lifecycle;
        this.cards = cards;
        this.json = json;
    }

    public record JobRow(long id, String type, String status, Long cardId, String cardName, String url, int attempts,
            String error, OffsetDateTime updatedAt) {
    }

    @GetMapping
    public List<JobRow> list(@RequestParam(defaultValue = "failed") String status) {
        return jobs.findByStatus(status).stream().map(this::row).toList();
    }

    @PostMapping("/{id}/retry")
    public JobRow retry(@PathVariable long id) {
        return row(lifecycle.retryFailed(id));
    }

    private JobRow row(Job job) {
        var payload = json.read(job.payload());
        Long cardId = payload != null && payload.has("card_id") ? payload.get("card_id").asLong() : null;
        String url = payload != null && payload.has("url") ? payload.get("url").asString() : null;
        String cardName = cardId == null ? null : cards.find(cardId).map(Card::name).orElse(null);
        return new JobRow(job.id(), job.type(), job.status(), cardId, cardName, url, job.attempts(), job.error(),
                job.updatedAt());
    }
}
