package com.pointproof.core.pipeline;

import com.pointproof.core.pipeline.DraftIntake.DraftRequest;
import com.pointproof.core.pipeline.DraftIntake.DraftResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Extraction results from the AI service worker (service token). */
@RestController
@RequestMapping("/internal/rule-drafts")
public class InternalDraftController {

    private final DraftIntake intake;

    public InternalDraftController(DraftIntake intake) {
        this.intake = intake;
    }

    public record Accepted(long ruleSetId, int version, String status) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Accepted create(@RequestBody DraftRequest request) {
        DraftResult r = intake.accept(request);
        return new Accepted(r.ruleSetId(), r.version(), r.status());
    }
}
