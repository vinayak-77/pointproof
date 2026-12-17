package com.pointproof.core.job;

import com.pointproof.core.support.ApiException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Job state machine (F2 D6): queued → running → succeeded, or → retry_wait (backoff) → queued, until
 * {@code maxAttempts} failures or a non-retryable error make it failed. core-api owns attempts and backoff; the
 * worker only reports.
 */
@Service
@EnableConfigurationProperties(JobProperties.class)
public class JobLifecycleService {

    private final JobRepository jobs;
    private final JobQueue queue;
    private final JobProperties properties;
    private final List<JobFinishedListener> listeners;

    public JobLifecycleService(JobRepository jobs, JobQueue queue, JobProperties properties,
            List<JobFinishedListener> listeners) {
        this.jobs = jobs;
        this.queue = queue;
        this.properties = properties;
        this.listeners = listeners;
    }

    @Transactional
    public Job start(long id) {
        Job job = jobs.findForUpdate(id).orElseThrow(() -> ApiException.notFound("job"));
        if (job.isFinal()) {
            throw ApiException.conflict("job " + id + " is already " + job.status());
        }
        jobs.markRunning(id);
        return jobs.find(id).orElseThrow();
    }

    /** Idempotent: a job that already succeeded stays as it is. */
    @Transactional
    public Job succeed(long id, String resultJson) {
        Job job = jobs.findForUpdate(id).orElseThrow(() -> ApiException.notFound("job"));
        if (job.isFinal()) {
            return job;
        }
        jobs.markSucceeded(id, resultJson);
        Job done = jobs.find(id).orElseThrow();
        listeners.forEach(l -> l.onJobFinished(done));
        return done;
    }

    @Transactional
    public Job failAttempt(long id, String error, boolean retryable) {
        Job job = jobs.findForUpdate(id).orElseThrow(() -> ApiException.notFound("job"));
        if (job.isFinal()) {
            return job;
        }
        int attempts = job.attempts() + 1;
        if (retryable && attempts < properties.maxAttempts()) {
            jobs.markRetry(id, attempts, OffsetDateTime.now().plus(backoff(attempts)), error);
            return jobs.find(id).orElseThrow();
        }
        jobs.markFailed(id, attempts, error);
        Job failed = jobs.find(id).orElseThrow();
        listeners.forEach(l -> l.onJobFinished(failed));
        return failed;
    }

    /** 30 s, 1 min, 2 min, 4 min for attempts 1 to 4 with the default first backoff. */
    public Duration backoff(int attempts) {
        return properties.firstBackoff().multipliedBy(1L << (attempts - 1));
    }

    /** Re-queues retry_wait jobs whose backoff has passed. Returns how many. */
    @Transactional
    public int requeueDueRetries() {
        List<Job> due = jobs.lockDueRetries(100);
        due.forEach(job -> queue.republish(job, false));
        return due.size();
    }

    /** Admin retry of a failed job: attempts start again from zero. */
    @Transactional
    public Job retryFailed(long id) {
        Job job = jobs.findForUpdate(id).orElseThrow(() -> ApiException.notFound("job"));
        if (!"failed".equals(job.status())) {
            throw ApiException.conflict("only failed jobs can be retried; job " + id + " is " + job.status());
        }
        queue.republish(job, true);
        return jobs.find(id).orElseThrow();
    }
}
