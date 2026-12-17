package com.pointproof.core.report;

import com.pointproof.core.security.ClientAddress;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    public record NewReport(@NotBlank String ruleKey, String note) {
    }

    public record Created(long reportId) {
    }

    public record Resolution(@NotBlank String reviewer, @NotBlank @Pattern(regexp = "accepted|dismissed") String outcome,
            String note) {
    }

    /** Public: anyone may report a problem with a published rule (rate limited per client and in total). */
    @PostMapping("/api/v1/cards/{slug}/reports")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Created report(@PathVariable String slug, @Valid @RequestBody NewReport body, HttpServletRequest request) {
        return new Created(service.create(slug, body.ruleKey(), body.note(), ClientAddress.of(request)));
    }

    @GetMapping("/admin/reports")
    public List<ReportService.Report> list(@RequestParam(defaultValue = "open") String status) {
        return service.list(status);
    }

    @PostMapping("/admin/reports/{id}/resolve")
    public ReportService.Report resolve(@PathVariable long id, @Valid @RequestBody Resolution body) {
        return service.resolve(id, "accepted".equals(body.outcome()), body.reviewer(), body.note());
    }
}
