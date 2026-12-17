package com.pointproof.core.card;

import com.pointproof.core.job.Job;
import com.pointproof.core.job.JobFinishedListener;
import com.pointproof.core.job.JobQueue;
import com.pointproof.core.job.JobRepository;
import com.pointproof.core.pipeline.SourceDocument;
import com.pointproof.core.pipeline.SourceDocumentRepository;
import com.pointproof.core.support.Json;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Fan-in after fetch (F2 D4). Runs in the transaction that finishes a job, under a lock on the refresh row, so when
 * two fetch callbacks finish at the same moment only the last one decides, and the extract job is queued once.
 */
@Component
public class RefreshCoordinator implements JobFinishedListener {

    private final RefreshRepository refreshes;
    private final JobRepository jobs;
    private final JobQueue queue;
    private final SourceDocumentRepository documents;
    private final CardRepository cards;
    private final Json json;

    public RefreshCoordinator(RefreshRepository refreshes, JobRepository jobs, JobQueue queue,
            SourceDocumentRepository documents, CardRepository cards, Json json) {
        this.cards = cards;
        this.refreshes = refreshes;
        this.jobs = jobs;
        this.queue = queue;
        this.documents = documents;
        this.json = json;
    }

    @Override
    public void onJobFinished(Job job) {
        if (Job.EXTRACT.equals(job.type())) {
            refreshes.finishExtracting(job.id(), "failed".equals(job.status()) ? "failed" : "done");
            return;
        }
        if (job.refreshId() == null) {
            return;
        }
        Refresh refresh = refreshes.findForUpdate(job.refreshId()).orElse(null);
        if (refresh == null) {
            return;
        }
        if (!"fetching".equals(refresh.status())) {
            return;
        }
        List<Job> fetches = jobs.findByRefresh(refresh.id(), Job.FETCH);
        if (fetches.stream().anyMatch(j -> !j.isFinal())) {
            return; // not the last one out
        }
        boolean anyChanged = fetches.stream().anyMatch(this::changed);
        boolean allFailed = fetches.stream().allMatch(j -> "failed".equals(j.status()));
        if (allFailed) {
            refreshes.updateStatus(refresh.id(), "failed");
            return;
        }
        if (!anyChanged && alreadyExtracted(refresh.cardId())) {
            refreshes.updateStatus(refresh.id(), "unchanged");
            return;
        }
        // Something changed, or nothing changed but these documents were never extracted successfully (an earlier
        // extract failed): queue it, or reuse the existing job for the same documents.
        queueExtract(refresh);
    }

    private boolean changed(Job fetch) {
        if (!"succeeded".equals(fetch.status()) || fetch.result() == null) {
            return false;
        }
        var result = json.read(fetch.result());
        return result.has("changed") && result.get("changed").asBoolean();
    }

    /** True when there is nothing to extract, or the card's latest documents were already extracted successfully. */
    private boolean alreadyExtracted(long cardId) {
        List<SourceDocument> latest = documents.latestForCard(cardId);
        if (latest.isEmpty()) {
            return true;
        }
        return jobs.findByKey(extractKey(cardId, latest)).map(j -> "succeeded".equals(j.status())).orElse(false);
    }

    private static String extractKey(long cardId, List<SourceDocument> latest) {
        return "extract:" + cardId + ":" + combinedHash(latest);
    }

    private void queueExtract(Refresh refresh) {
        List<SourceDocument> latest = documents.latestForCard(refresh.cardId());
        String key = extractKey(refresh.cardId(), latest);
        Optional<Job> existing = jobs.findByKey(key);
        if (existing.isPresent()) {
            Job job = existing.get();
            refreshes.linkExtractJob(refresh.id(), job.id());
            switch (job.status()) {
                case "succeeded" -> refreshes.updateStatus(refresh.id(), "done");
                case "failed" -> {
                    queue.republish(job, true);
                    refreshes.updateStatus(refresh.id(), "extracting");
                }
                default -> refreshes.updateStatus(refresh.id(), "extracting");
            }
            return;
        }
        List<Map<String, Object>> docs = new ArrayList<>();
        for (SourceDocument d : latest) {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("source_document_id", d.id());
            doc.put("url", d.url());
            doc.put("kind", d.kind());
            doc.put("sha256", d.sha256());
            doc.put("object_key", d.objectKey());
            docs.add(doc);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("card_id", refresh.cardId());
        payload.put("card_slug", cards.find(refresh.cardId()).orElseThrow().slug());
        payload.put("refresh_id", refresh.id());
        payload.put("documents", docs);
        long jobId = queue.enqueue(Job.EXTRACT, key, json.write(payload), refresh.id());
        refreshes.linkExtractJob(refresh.id(), jobId);
        refreshes.updateStatus(refresh.id(), "extracting");
    }

    /** SHA-256 over the sorted document hashes: the same set of documents always gives the same extract key. */
    static String combinedHash(List<SourceDocument> docs) {
        String joined = String.join("\n", docs.stream().map(SourceDocument::sha256).sorted().toList());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(joined.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
