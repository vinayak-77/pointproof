package com.pointproof.core.statement;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** F7: the AI service's side. The transactions arrive already masked. */
@RestController
public class InternalStatementController {

    private final StatementService statements;

    public InternalStatementController(StatementService statements) {
        this.statements = statements;
    }

    @PostMapping("/internal/statements/{id}/parsed")
    public Map<String, Object> parsed(@PathVariable long id, @RequestBody StatementService.Parsed body) {
        return statements.parsed(id, body);
    }

    public record Failure(String message) {
    }

    @PostMapping("/internal/statements/{id}/failed")
    public ResponseEntity<Void> failed(@PathVariable long id, @RequestBody Failure body) {
        statements.failed(id, body.message());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/internal/statements/{id}/file-deleted")
    public ResponseEntity<Void> fileDeleted(@PathVariable long id) {
        statements.fileDeleted(id);
        return ResponseEntity.noContent().build();
    }
}
