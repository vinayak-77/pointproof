package com.pointproof.core.job;

import com.pointproof.core.support.Json;
import tools.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Job callbacks from the AI service worker (service token). */
@RestController
@RequestMapping("/internal/jobs")
public class InternalJobController {

    private final JobLifecycleService lifecycle;
    private final Json json;

    public InternalJobController(JobLifecycleService lifecycle, Json json) {
        this.lifecycle = lifecycle;
        this.json = json;
    }

    public record JobView(long id, String type, String status, int attempts, JsonNode payload, JsonNode result,
            String error, Long refreshId, OffsetDateTime nextRunAt) {
    }

    public record SucceedRequest(JsonNode result) {
    }

    public record FailRequest(String error, Boolean retryable) {
    }

    @PostMapping("/{id}/start")
    public JobView start(@PathVariable long id) {
        return view(lifecycle.start(id));
    }

    @PostMapping("/{id}/succeed")
    public JobView succeed(@PathVariable long id, @RequestBody(required = false) SucceedRequest request) {
        JsonNode result = request == null ? null : request.result();
        return view(lifecycle.succeed(id, result == null ? "{}" : json.write(result)));
    }

    @PostMapping("/{id}/fail-attempt")
    public JobView failAttempt(@PathVariable long id, @RequestBody FailRequest request) {
        String error = request.error() == null || request.error().isBlank() ? "unknown error" : request.error();
        boolean retryable = request.retryable() == null || request.retryable();
        return view(lifecycle.failAttempt(id, truncate(error), retryable));
    }

    JobView view(Job job) {
        return new JobView(job.id(), job.type(), job.status(), job.attempts(), json.read(job.payload()),
                json.read(job.result()), job.error(), job.refreshId(), job.nextRunAt());
    }

    private static String truncate(String error) {
        return error.length() > 4000 ? error.substring(0, 4000) : error;
    }
}
