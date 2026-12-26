package com.pointproof.core.pipeline;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Pipeline callbacks from the AI service worker (service token). */
@RestController
@RequestMapping("/internal/source-documents")
public class InternalPipelineController {

    private final SourceDocumentIntake intake;

    public InternalPipelineController(SourceDocumentIntake intake) {
        this.intake = intake;
    }

    public record NewDocument(@NotNull Long jobId, @NotNull Long cardSourceId, @NotBlank String url,
            @NotBlank @Pattern(regexp = "html|pdf") String kind,
            @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String sha256, @NotBlank String objectKey,
            @Pattern(regexp = "[0-9a-f]{64}") String textSha256) {
    }

    public record IntakeResult(boolean changed, Long sourceDocumentId) {
    }

    public record DocumentText(@NotNull String text) {
    }

    @PostMapping
    public IntakeResult create(@Valid @RequestBody NewDocument request) {
        return intake.accept(request);
    }

    /** F9-S2: the normalised text, for the diff job. */
    @GetMapping("/{id}/text")
    public DocumentText text(@PathVariable long id) {
        return new DocumentText(intake.text(id));
    }

    @PutMapping("/{id}/text")
    public void saveText(@PathVariable long id, @Valid @RequestBody DocumentText request) {
        intake.saveText(id, request.text());
    }
}
