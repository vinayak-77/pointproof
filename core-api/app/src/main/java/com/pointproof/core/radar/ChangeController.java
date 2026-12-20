package com.pointproof.core.radar;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** F9-S2: the AI service's passages in, and the admin's list of changes with a close button. */
@RestController
public class ChangeController {

    private final ChangeDetection changes;

    public ChangeController(ChangeDetection changes) {
        this.changes = changes;
    }

    @PostMapping("/internal/term-changes")
    public Map<String, Object> store(@RequestBody ChangeDetection.Changes body) {
        return changes.store(body);
    }

    @GetMapping("/admin/term-changes")
    public List<ChangeDetection.Change> list(@RequestParam(required = false) String status) {
        return changes.list(status);
    }

    public record Close(@NotBlank String reviewer) {
    }

    @PostMapping("/admin/term-changes/{id}/close")
    public ChangeDetection.Change close(@PathVariable long id, @Valid @RequestBody Close body) {
        return changes.close(id, body.reviewer());
    }
}
