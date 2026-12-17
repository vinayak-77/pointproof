package com.pointproof.core.job;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates jobs together with their outbox row, in the caller's transaction (transactional outbox): a job is
 * published only if the work that created it commits.
 */
@Service
public class JobQueue {

    private final JobRepository jobs;
    private final OutboxRepository outbox;

    public JobQueue(JobRepository jobs, OutboxRepository outbox) {
        this.jobs = jobs;
        this.outbox = outbox;
    }

    /** Creates a job and its outbox row. Must run inside a transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long enqueue(String type, String idempotencyKey, String payloadJson, Long refreshId) {
        long id = jobs.insert(type, idempotencyKey, payloadJson, refreshId);
        outbox.insert(id, Job.streamFor(type));
        return id;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Job> existing(String idempotencyKey) {
        return jobs.findByKey(idempotencyKey);
    }

    /** Puts a job back on its stream (used by retries and by the admin retry button). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void republish(Job job, boolean resetAttempts) {
        jobs.requeue(job.id(), resetAttempts);
        outbox.insert(job.id(), Job.streamFor(job.type()));
    }
}
