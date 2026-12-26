package com.pointproof.core.chat;

import com.pointproof.core.chat.ChatService.AiRequest;
import com.pointproof.core.security.SecurityProperties;
import com.pointproof.core.support.Json;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sends a turn to the AI service and copies its Server-Sent Events to the browser as they arrive. The AI service
 * stores the checked answer itself (POST /internal/chat/answers) before it sends it. When the AI service cannot be
 * reached or fails, this sends one "answer" event with a plain apology and stores it, so the user never waits on a
 * dead stream.
 */
@Component
public class AiTurnRelay {

    private static final Logger log = LoggerFactory.getLogger(AiTurnRelay.class);
    static final String UNAVAILABLE = "The assistant is not available right now. The best-card form still works.";

    /** HTTP/1.1 on purpose: Java's default first asks to upgrade to HTTP/2, and uvicorn answers that with 400. */
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final ChatProperties properties;
    private final SecurityProperties security;
    private final ChatService chats;
    private final Json json;

    public AiTurnRelay(ChatProperties properties, SecurityProperties security, ChatService chats, Json json) {
        this.properties = properties;
        this.security = security;
        this.chats = chats;
        this.json = json;
    }

    /** The first event names the conversation, so a new chat's page can link to it. */
    public void relay(AiRequest request, OutputStream out) throws IOException {
        write(out, "conversation", Map.of("conversation_id", request.conversationId()));
        HttpRequest http = HttpRequest.newBuilder(URI.create(properties.aiServiceUrl() + "/agent/turn"))
                .timeout(Duration.ofSeconds(properties.timeoutSeconds()))
                .header("Authorization", "Bearer " + security.serviceToken())
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json.write(request)))
                .build();
        boolean answered = false;
        try {
            HttpResponse<InputStream> response = client.send(http, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                log.warn("AI service answered {} for conversation {}", response.statusCode(), request.conversationId());
                response.body().close();
            } else {
                answered = copy(response.body(), out);
            }
        } catch (IOException e) {
            log.warn("AI service unreachable for conversation {}: {}", request.conversationId(), e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (!answered) {
            chats.saveFailure(request.conversationId(), UNAVAILABLE);
            write(out, "answer", Map.of("text", UNAVAILABLE, "citations", List.of(), "outcome", "error"));
            write(out, "done", Map.of());
        }
    }

    /** Copies the stream; true when it carried an answer event (the AI service stored that answer). */
    private boolean copy(InputStream in, OutputStream out) throws IOException {
        boolean answered = false;
        StringBuilder seen = new StringBuilder();
        byte[] buffer = new byte[4096];
        try (in) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
                out.flush();
                if (!answered) {
                    seen.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
                    answered = seen.indexOf("event: answer") >= 0;
                    if (seen.length() > 16_384) {
                        seen.delete(0, seen.length() - 64);
                    }
                }
            }
        }
        return answered;
    }

    private void write(OutputStream out, String event, Object data) throws IOException {
        out.write(("event: " + event + "\ndata: " + json.write(data) + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
