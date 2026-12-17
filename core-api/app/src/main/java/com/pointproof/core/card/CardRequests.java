package com.pointproof.core.card;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class CardRequests {

    private CardRequests() {
    }

    public record SourceUrl(@NotBlank String url, @Pattern(regexp = "html|pdf") String kindHint) {
    }

    public record CreateCard(
            @NotBlank @Pattern(regexp = "^[a-z0-9][a-z0-9-]*$") String slug,
            @NotBlank String issuer,
            @NotBlank String name,
            @NotBlank String network,
            String variant,
            @NotEmpty @Size(max = 5) List<@Valid SourceUrl> urls,
            String requestedBy) {
    }

    public record RefreshRequest(String requestedBy) {
    }

    public record Created(long cardId, long refreshId, List<Long> jobIds) {
    }

    public record RefreshStarted(long refreshId, List<Long> jobIds) {
    }
}
