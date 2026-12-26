package com.pointproof.core.pipeline;

import com.pointproof.core.card.CardRepository;
import com.pointproof.core.chat.TermChunks;
import com.pointproof.core.card.CardSource;
import com.pointproof.core.job.Job;
import com.pointproof.core.job.JobRepository;
import com.pointproof.core.pipeline.InternalPipelineController.IntakeResult;
import com.pointproof.core.pipeline.InternalPipelineController.NewDocument;
import com.pointproof.core.radar.ChangeDetection;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Hashes;
import com.pointproof.core.support.Json;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Change check for fetched documents (F2-S2). A document whose bytes or readable text equal the latest document of the
 * same source is not stored again, so an unchanged terms page never leads to a second extraction. The text matters
 * because a bank can serve copies of one page whose hidden ids differ (REAL C12).
 */
@Service
public class SourceDocumentIntake {

    private final SourceDocumentRepository documents;
    private final CardRepository cards;
    private final JobRepository jobs;
    private final Json json;
    private final ChangeDetection changes;
    private final TermChunks termChunks;

    public SourceDocumentIntake(SourceDocumentRepository documents, CardRepository cards, JobRepository jobs,
            Json json, ChangeDetection changes, TermChunks termChunks) {
        this.changes = changes;
        this.termChunks = termChunks;
        this.documents = documents;
        this.cards = cards;
        this.jobs = jobs;
        this.json = json;
    }

    @Transactional
    public IntakeResult accept(NewDocument request) {
        Job job = jobs.find(request.jobId()).orElseThrow(() -> ApiException.notFound("job"));
        if (!Job.FETCH.equals(job.type())) {
            throw ApiException.badRequest("not a fetch job", List.of("job " + job.id() + " is " + job.type()));
        }
        long payloadSource = json.read(job.payload()).get("card_source_id").asLong();
        if (payloadSource != request.cardSourceId()) {
            throw ApiException.badRequest("card_source_id does not match the job",
                    List.of("job is for source " + payloadSource));
        }
        CardSource source = cards.findSource(request.cardSourceId())
                .orElseThrow(() -> ApiException.notFound("card source"));
        Optional<SourceDocument> latest = documents.latestForSource(source.id());
        if (latest.isPresent() && same(latest.get(), request)) {
            return new IntakeResult(false, latest.get().id());
        }
        long id = documents.insert(source.cardId(), source.id(), request.url(), request.kind(), request.sha256(),
                request.objectKey());
        return new IntakeResult(true, id);
    }

    private static boolean same(SourceDocument latest, NewDocument fetched) {
        return latest.sha256().equals(fetched.sha256())
                || (latest.normalisedText() != null && fetched.textSha256() != null
                        && Hashes.sha256(latest.normalisedText()).equals(fetched.textSha256()));
    }

    @Transactional
    public void saveText(long id, String text) {
        SourceDocument doc = documents.find(id).orElseThrow(() -> ApiException.notFound("source document"));
        documents.saveNormalisedText(id, text);
        changes.queueDiff(doc); // F9-S2: compare with the previous version of the same source
        termChunks.replace(id, text); // F6-S3: passages for the chat's terms search
    }

    public String text(long id) {
        SourceDocument doc = documents.find(id).orElseThrow(() -> ApiException.notFound("source document"));
        if (doc.normalisedText() == null) {
            throw ApiException.notFound("text of source document " + id);
        }
        return doc.normalisedText();
    }
}
