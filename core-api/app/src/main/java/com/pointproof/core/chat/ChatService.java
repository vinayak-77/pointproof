package com.pointproof.core.chat;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.account.AppUser;
import com.pointproof.core.beta.Invites;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.FixedWindowLimiter;
import com.pointproof.core.support.Json;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * F6: conversations and their messages, and the checks before a question reaches the AI service: who may chat this
 * month (budget level), the daily quota, and the history that goes with the question (the last few turns, plus a
 * one-line list of older questions in place of a model-written summary, F6 D5).
 */
@Service
@EnableConfigurationProperties(ChatProperties.class)
public class ChatService {

    static final int MAX_MESSAGE = 1000;
    static final int MAX_ANSWER = 8000;
    static final int SUMMARY_QUESTIONS = 5;
    static final Set<String> OUTCOMES = Set.of("grounded", "regenerated", "template", "declined", "limited", "error");
    static final String PAUSED = "Chat is paused for the rest of this month. The best-card form still works.";
    static final String BETA_ONLY = "Chat is open to beta testers only for the rest of this month. "
            + "The best-card form still works.";

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final Invites invites;
    private final ChatBudget budget;
    private final FixedWindowLimiter limiter;
    private final ChatProperties properties;
    private final Json json;

    public ChatService(JdbcClient jdbc, AccountService accounts, Invites invites, ChatBudget budget,
            FixedWindowLimiter limiter, ChatProperties properties, Json json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.invites = invites;
        this.budget = budget;
        this.limiter = limiter;
        this.properties = properties;
        this.json = json;
    }

    public record Status(String mode, String reason, int dailyQuota, long remainingToday) {
    }

    public record Turn(String role, String text) {
    }

    /** What core-api sends to the AI service's POST /agent/turn. */
    public record AiRequest(long conversationId, long userId, String message, List<Turn> history, String summary) {
    }

    public record ChatAsk(Long conversationId, String message) {
    }

    public record Conversation(long id, String title, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    public record Message(long id, String role, String text, JsonNode citations, String outcome,
            OffsetDateTime createdAt) {
    }

    public record Thread(long id, String title, List<Message> messages) {
    }

    public record Answer(long conversationId, long userId, String text, JsonNode citations, String outcome) {
    }

    public Status status(long userId) {
        AppUser user = accounts.me(userId);
        long used = limiter.used("chat", "user:" + userId, Duration.ofDays(1));
        long remaining = Math.max(0, properties.dailyQuota() - used);
        String blocked = blocked(user);
        return new Status(blocked == null ? "chat" : "form", blocked, properties.dailyQuota(), remaining);
    }

    /** Null when the user may chat this month; otherwise why not. */
    private String blocked(AppUser user) {
        return switch (budget.level()) {
            case OPEN -> null;
            case BETA_ONLY -> invites.invited(user.email()) ? null : BETA_ONLY;
            case FORM_ONLY -> PAUSED;
        };
    }

    /** Checks the question, counts it against the quota, stores it, and returns what to send to the AI service. */
    @Transactional
    public AiRequest start(long userId, ChatAsk ask) {
        AppUser user = accounts.me(userId);
        String message = ask.message() == null ? "" : ask.message().strip();
        if (message.isEmpty() || message.length() > MAX_MESSAGE) {
            throw ApiException.badRequest("ask a question of 1 to " + MAX_MESSAGE + " characters", List.of());
        }
        String blocked = blocked(user);
        if (blocked != null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, blocked, List.of(), Map.of("mode", "form"));
        }
        limiter.hit("chat", "user:" + userId, Duration.ofDays(1), properties.dailyQuota(),
                "you have asked " + properties.dailyQuota() + " questions today, the most for one day. "
                        + "The best-card form still works.");
        long conversationId = ask.conversationId() == null ? create(userId, message) : own(userId, ask.conversationId());
        List<Turn> earlier = jdbc.sql("""
                SELECT role, text FROM chat_message WHERE conversation_id = :c ORDER BY id DESC LIMIT :n""")
                .param("c", conversationId).param("n", properties.historyTurns() * 2).query(Turn.class).list();
        List<Turn> history = new ArrayList<>(earlier);
        Collections.reverse(history);
        // A window that starts with an answer has lost its question: drop it so the history starts with the user.
        while (!history.isEmpty() && !history.getFirst().role().equals("user")) {
            history.removeFirst();
        }
        String summary = summary(conversationId, earlier.size());
        insert(conversationId, "user", message, "[]", null);
        return new AiRequest(conversationId, userId, message, history, summary);
    }

    /** "Earlier in this chat you asked: ...", from the questions older than the history window. */
    private String summary(long conversationId, int inWindow) {
        List<String> older = jdbc.sql("""
                SELECT text FROM chat_message WHERE conversation_id = :c AND role = 'user'
                  AND id < coalesce((SELECT min(id) FROM (SELECT id FROM chat_message WHERE conversation_id = :c
                                                          ORDER BY id DESC LIMIT :w) AS recent), 0)
                ORDER BY id DESC LIMIT :n""")
                .param("c", conversationId).param("w", Math.max(inWindow, 1)).param("n", SUMMARY_QUESTIONS)
                .query(String.class).list();
        if (inWindow == 0 || older.isEmpty()) {
            return null;
        }
        List<String> shown = new ArrayList<>();
        for (int i = older.size() - 1; i >= 0; i--) {
            String q = older.get(i);
            shown.add(q.length() > 120 ? q.substring(0, 117) + "..." : q);
        }
        return "Earlier in this chat the user asked: " + String.join(" | ", shown);
    }

    private long create(long userId, String message) {
        String title = message.length() > 80 ? message.substring(0, 77) + "..." : message;
        return jdbc.sql("INSERT INTO chat_conversation (user_id, title) VALUES (:u, :t) RETURNING id")
                .param("u", userId).param("t", title).query(Long.class).single();
    }

    private long own(long userId, long conversationId) {
        return jdbc.sql("SELECT id FROM chat_conversation WHERE id = :c AND user_id = :u")
                .param("c", conversationId).param("u", userId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.notFound("conversation"));
    }

    private void insert(long conversationId, String role, String text, String citations, String outcome) {
        jdbc.sql("""
                INSERT INTO chat_message (conversation_id, role, text, citations, outcome)
                VALUES (:c, :r, :t, CAST(:cit AS jsonb), :o)""")
                .param("c", conversationId).param("r", role).param("t", text).param("cit", citations)
                .param("o", outcome).update();
        jdbc.sql("UPDATE chat_conversation SET updated_at = now() WHERE id = :c").param("c", conversationId).update();
    }

    /** The AI service's checked answer for a turn (internal). */
    @Transactional
    public void saveAnswer(Answer answer) {
        own(answer.userId(), answer.conversationId());
        List<String> problems = new ArrayList<>();
        if (answer.text() == null || answer.text().isBlank() || answer.text().length() > MAX_ANSWER) {
            problems.add("text: 1 to " + MAX_ANSWER + " characters");
        }
        if (answer.citations() != null && !answer.citations().isArray()) {
            problems.add("citations: a list");
        }
        if (!OUTCOMES.contains(answer.outcome())) {
            problems.add("outcome: one of " + OUTCOMES);
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this answer is not valid", problems);
        }
        insert(answer.conversationId(), "assistant", answer.text(),
                answer.citations() == null ? "[]" : json.write(answer.citations()), answer.outcome());
    }

    /** Stored when the AI service could not be reached, so the conversation shows what happened. */
    public void saveFailure(long conversationId, String text) {
        insert(conversationId, "assistant", text, "[]", "error");
    }

    public List<Conversation> conversations(long userId) {
        accounts.me(userId);
        return jdbc.sql("""
                SELECT id, title, created_at, updated_at FROM chat_conversation WHERE user_id = :u
                ORDER BY updated_at DESC, id DESC LIMIT 20""").param("u", userId).query(Conversation.class).list();
    }

    public Thread thread(long userId, long conversationId) {
        accounts.me(userId);
        own(userId, conversationId);
        String title = jdbc.sql("SELECT title FROM chat_conversation WHERE id = :c").param("c", conversationId)
                .query(String.class).single();
        record Row(long id, String role, String text, String citations, String outcome, OffsetDateTime createdAt) {
        }
        List<Message> messages = jdbc.sql("""
                SELECT id, role, text, citations::text AS citations, outcome, created_at FROM chat_message
                WHERE conversation_id = :c ORDER BY id""").param("c", conversationId).query(Row.class).list().stream()
                .map(r -> new Message(r.id(), r.role(), r.text(), json.read(r.citations()), r.outcome(), r.createdAt()))
                .toList();
        return new Thread(conversationId, title, messages);
    }

    @Transactional
    public void delete(long userId, long conversationId) {
        own(userId, conversationId);
        jdbc.sql("DELETE FROM chat_conversation WHERE id = :c").param("c", conversationId).update();
    }
}
