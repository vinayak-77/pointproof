package com.pointproof.core.review;

import com.pointproof.core.review.ReviewService.DraftDetail;
import com.pointproof.core.review.ReviewService.DraftSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Review queue for drafts (admin token). */
@RestController
@RequestMapping("/admin/review")
public class ReviewController {

    private final ReviewService service;
    private final PublishService publish;

    public ReviewController(ReviewService service, PublishService publish) {
        this.service = service;
        this.publish = publish;
    }

    public record Decision(@NotBlank String reviewer, String note) {
    }

    public record Edit(@NotBlank String reviewer, @NotNull JsonNode rules, JsonNode citations, String note) {
    }

    public record PublishRequest(@NotBlank String reviewer) {
    }

    @GetMapping("/drafts")
    public List<DraftSummary> drafts() {
        return service.drafts();
    }

    @GetMapping("/drafts/{id}")
    public DraftDetail draft(@PathVariable long id) {
        return service.draft(id);
    }

    @PostMapping("/items/{id}/approve")
    public ReviewItem approve(@PathVariable long id, @Valid @RequestBody Decision body) {
        return service.decide(id, true, body.reviewer(), body.note());
    }

    @PostMapping("/items/{id}/reject")
    public ReviewItem reject(@PathVariable long id, @Valid @RequestBody Decision body) {
        return service.decide(id, false, body.reviewer(), body.note());
    }

    @PutMapping("/drafts/{id}/rules")
    public DraftDetail edit(@PathVariable long id, @Valid @RequestBody Edit body) {
        return service.edit(id, body.reviewer(), body.rules(), body.citations(), body.note());
    }

    @PostMapping("/drafts/{id}/reject")
    public DraftDetail rejectDraft(@PathVariable long id, @Valid @RequestBody Decision body) {
        service.rejectDraft(id, body.reviewer(), body.note());
        return service.draft(id);
    }

    @PostMapping("/drafts/{id}/publish")
    public DraftDetail publish(@PathVariable long id, @Valid @RequestBody PublishRequest body) {
        publish.publish(id, body.reviewer());
        return service.draft(id);
    }
}
