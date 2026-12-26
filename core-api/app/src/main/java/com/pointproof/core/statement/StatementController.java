package com.pointproof.core.statement;

import com.pointproof.core.beta.UserLimits;
import com.pointproof.core.security.CurrentUser;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** F7: a signed-in user's statements. Another user's statement is "not found". */
@RestController
public class StatementController {

    private final StatementService statements;
    private final StatementReport reports;

    private final UserLimits limits;

    public StatementController(StatementService statements, StatementReport reports, UserLimits limits) {
        this.limits = limits;
        this.statements = statements;
        this.reports = reports;
    }

    /** 201 for a new upload; 200 with the existing statement when the same file was uploaded before. */
    @PostMapping(path = "/api/v1/me/statements", consumes = "multipart/form-data")
    public ResponseEntity<StatementService.Summary> upload(@RequestParam(name = "file", required = false) MultipartFile file,
            @RequestParam(name = "wallet_card_id", required = false) Long walletCardId,
            @RequestParam(name = "password", required = false) String password) throws IOException {
        limits.statementUpload(CurrentUser.id());
        byte[] bytes = file == null ? null : file.getBytes();
        StatementService.Upload u = statements.upload(CurrentUser.id(), walletCardId, bytes, password);
        return ResponseEntity.status(u.created() ? HttpStatus.CREATED : HttpStatus.OK).body(u.statement());
    }

    @GetMapping("/api/v1/me/statements")
    public java.util.List<StatementService.Summary> list() {
        return statements.list(CurrentUser.id());
    }

    @GetMapping("/api/v1/me/statements/{id}")
    public StatementService.Detail detail(@PathVariable long id) {
        return statements.detail(CurrentUser.id(), id);
    }

    @GetMapping("/api/v1/me/statements/{id}/report")
    public StatementReport.Report report(@PathVariable long id) {
        return reports.report(CurrentUser.id(), id);
    }

    public record Correction(String category) {
    }

    @PatchMapping("/api/v1/me/statements/{id}/transactions/{txnId}")
    public StatementService.Txn correct(@PathVariable long id, @PathVariable long txnId,
            @RequestBody Correction body) {
        return statements.correct(CurrentUser.id(), id, txnId, body.category());
    }
}
