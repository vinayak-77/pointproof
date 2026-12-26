package com.pointproof.core.statement;

import com.pointproof.core.account.AccountService;
import com.pointproof.core.job.Job;
import com.pointproof.core.job.JobFinishedListener;
import com.pointproof.core.job.JobQueue;
import com.pointproof.core.notification.NotificationService;
import com.pointproof.core.points.PointsService;
import com.pointproof.core.recommend.MerchantCategoriser;
import com.pointproof.core.recommend.SpendService;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import com.pointproof.engine.Category;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F7: statement upload (S1), the parsed and masked transactions the AI service sends back (S2, S3), categories and
 * corrections (S4). The report is in {@link StatementReport}.
 *
 * <p>The PDF password is never written to the database or a log: it waits in Redis under
 * {@code statement:password:{id}} for at most an hour and is removed when the parse job ends (D3).
 */
@Service
public class StatementService implements JobFinishedListener {

    public static final String JOB_TYPE = "statement.parse";
    static final int MAX_BYTES = 10 * 1024 * 1024;
    static final Duration PASSWORD_TTL = Duration.ofHours(1);
    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private final JdbcClient jdbc;
    private final AccountService accounts;
    private final StatementStore store;
    private final JobQueue queue;
    private final StringRedisTemplate redis;
    private final MerchantCategoriser categoriser;
    private final NotificationService notifications;
    private final PointsService points;
    private final Json json;

    public StatementService(JdbcClient jdbc, AccountService accounts, StatementStore store, JobQueue queue,
            StringRedisTemplate redis, MerchantCategoriser categoriser, NotificationService notifications,
            PointsService points, Json json) {
        this.jdbc = jdbc;
        this.accounts = accounts;
        this.store = store;
        this.queue = queue;
        this.redis = redis;
        this.categoriser = categoriser;
        this.notifications = notifications;
        this.points = points;
        this.json = json;
    }

    public record CardRef(long walletCardId, String slug, String name, String issuer) {
    }

    /** {@code error} is a message for the user when parsing failed; {@code needsCheck} when the fallback read it. */
    public record Summary(long id, CardRef card, String status, String layout, boolean needsCheck,
            LocalDate periodStart, LocalDate periodEnd, int transactions, String error, boolean fileDeleted,
            OffsetDateTime createdAt) {
    }

    public record Txn(long id, int line, LocalDate date, String description, String merchant, BigDecimal amount,
            String kind, String category, String categorySource, boolean international) {
    }

    public record Detail(Summary statement, List<Txn> transactions) {
    }

    public record Upload(Summary statement, boolean created) {
    }

    // ---- S1 upload ----

    @Transactional
    public Upload upload(long userId, Long walletCardId, byte[] pdf, String password) {
        accounts.me(userId);
        List<String> problems = new ArrayList<>();
        if (walletCardId == null) {
            problems.add("wallet_card_id: required");
        }
        if (pdf == null || pdf.length == 0) {
            problems.add("file: choose a PDF statement");
        } else if (pdf.length > MAX_BYTES) {
            problems.add("file: at most 10 MB");
        } else if (!startsWith(pdf, PDF_MAGIC)) {
            problems.add("file: this is not a PDF");
        }
        if (password != null && password.length() > 100) {
            problems.add("password: at most 100 characters");
        }
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this statement cannot be uploaded", problems);
        }
        boolean own = jdbc.sql("SELECT count(*) FROM wallet_card WHERE id = :w AND user_id = :u")
                .param("w", walletCardId).param("u", userId).query(Integer.class).single() == 1;
        if (!own) {
            throw ApiException.notFound("wallet card");
        }
        String sha = sha256(pdf);
        var existing = jdbc.sql("SELECT id, status FROM statement WHERE user_id = :u AND file_sha256 = :s")
                .param("u", userId).param("s", sha).query((rs, i) -> Map.entry(rs.getLong(1), rs.getString(2)))
                .optional();
        if (existing.isPresent()) {
            if (!"failed".equals(existing.get().getValue())) {
                return new Upload(summary(userId, existing.get().getKey()), false);
            }
            // A failed upload can be tried again (a wrong password, for example).
            jdbc.sql("DELETE FROM statement WHERE id = :id").param("id", existing.get().getKey()).update();
        }
        long id = jdbc.sql("""
                INSERT INTO statement (user_id, wallet_card_id, file_sha256, file_bytes, status)
                VALUES (:u, :w, :s, :b, 'parsing') RETURNING id""")
                .param("u", userId).param("w", walletCardId).param("s", sha).param("b", pdf.length)
                .query(Long.class).single();
        String key = objectKey(id);
        store.put(key, pdf);
        boolean hasPassword = password != null && !password.isEmpty();
        if (hasPassword) {
            redis.opsForValue().set(passwordKey(id), password, PASSWORD_TTL);
        }
        String payload = json.write(Map.of("statement_id", id, "wallet_card_id", walletCardId, "object_key", key,
                "has_password", hasPassword));
        long jobId = queue.enqueue(JOB_TYPE, "statement:" + userId + ":" + sha + ":" + id, payload, null);
        jdbc.sql("UPDATE statement SET job_id = :j WHERE id = :id").param("j", jobId).param("id", id).update();
        return new Upload(summary(userId, id), true);
    }

    static String objectKey(long statementId) {
        return S3StatementStore.PREFIX + statementId + ".pdf";
    }

    static String passwordKey(long statementId) {
        return "statement:password:" + statementId;
    }

    // ---- reads ----

    private static final String SUMMARY = """
            SELECT s.id, s.status, s.layout, s.needs_check, s.period_start, s.period_end, s.error,
                   s.file_deleted_at IS NOT NULL AS file_deleted, s.created_at, s.wallet_card_id,
                   c.slug, c.name, c.issuer,
                   (SELECT count(*) FROM statement_txn t WHERE t.statement_id = s.id) AS transactions
            FROM statement s JOIN wallet_card w ON w.id = s.wallet_card_id JOIN card c ON c.id = w.card_id
            WHERE s.user_id = :u""";

    private Summary map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Summary(rs.getLong("id"), new CardRef(rs.getLong("wallet_card_id"), rs.getString("slug"),
                rs.getString("name"), rs.getString("issuer")), rs.getString("status"), rs.getString("layout"),
                rs.getBoolean("needs_check"), rs.getObject("period_start", LocalDate.class),
                rs.getObject("period_end", LocalDate.class), rs.getInt("transactions"), rs.getString("error"),
                rs.getBoolean("file_deleted"), rs.getObject("created_at", OffsetDateTime.class));
    }

    public List<Summary> list(long userId) {
        accounts.me(userId);
        return jdbc.sql(SUMMARY + " ORDER BY s.created_at DESC, s.id DESC LIMIT 50").param("u", userId)
                .query((rs, i) -> map(rs)).list();
    }

    public Summary summary(long userId, long id) {
        return jdbc.sql(SUMMARY + " AND s.id = :id").param("u", userId).param("id", id)
                .query((rs, i) -> map(rs)).optional().orElseThrow(() -> ApiException.notFound("statement"));
    }

    public Detail detail(long userId, long id) {
        accounts.me(userId);
        Summary s = summary(userId, id);
        return new Detail(s, transactions(id));
    }

    List<Txn> transactions(long statementId) {
        return jdbc.sql("""
                SELECT id, line, txn_date AS date, description, merchant_norm AS merchant, amount, kind, category,
                       category_source, international
                FROM statement_txn WHERE statement_id = :s ORDER BY txn_date, line""")
                .param("s", statementId).query(Txn.class).list();
    }

    // ---- S4 corrections ----

    @Transactional
    public Txn correct(long userId, long statementId, long txnId, String category) {
        accounts.me(userId);
        summary(userId, statementId);
        Category parsed;
        try {
            parsed = Category.valueOf(category == null ? "" : category.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("this category is not valid", List.of("category: one of the categories"));
        }
        String value = parsed.name().toLowerCase(Locale.ROOT);
        var row = jdbc.sql("SELECT merchant_norm, spend_id, kind FROM statement_txn WHERE id = :t AND statement_id = :s")
                .param("t", txnId).param("s", statementId)
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getObject(2, Long.class), rs.getString(3)})
                .optional().orElseThrow(() -> ApiException.notFound("transaction"));
        jdbc.sql("UPDATE statement_txn SET category = :c, category_source = 'user' WHERE id = :t")
                .param("c", value).param("t", txnId).update();
        if (row[1] != null) {
            jdbc.sql("UPDATE spend SET category = :c WHERE id = :id AND user_id = :u").param("c", value)
                    .param("id", row[1]).param("u", userId).update();
        }
        if (row[0] != null) {
            jdbc.sql("""
                    INSERT INTO merchant_suggestion (merchant_norm, category, user_id) VALUES (:m, :c, :u)
                    ON CONFLICT DO NOTHING""").param("m", row[0]).param("c", value).param("u", userId).update();
        }
        return transactions(statementId).stream().filter(t -> t.id() == txnId).findFirst().orElseThrow();
    }

    // ---- S2, S3: the AI service's answer ----

    /** One parsed transaction. {@code description} is already masked by the AI service. */
    public record ParsedTxn(Integer line, LocalDate date, String description, BigDecimal amount, String kind,
            Boolean international) {
    }

    public record Parsed(String layout, Boolean needsCheck, LocalDate periodStart, LocalDate periodEnd,
            List<ParsedTxn> transactions) {
    }

    /** Stores the transactions, adds the debits as spends and tells the user. Repeating it changes nothing. */
    @Transactional
    public Map<String, Object> parsed(long statementId, Parsed body) {
        var row = jdbc.sql("SELECT user_id, wallet_card_id, status FROM statement WHERE id = :id FOR UPDATE")
                .param("id", statementId)
                .query((rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getString(3)}).optional()
                .orElseThrow(() -> ApiException.notFound("statement"));
        long userId = (long) row[0];
        long walletCardId = (long) row[1];
        if ("ready".equals(row[2])) {
            return Map.of("statement_id", statementId, "status", "ready", "repeated", true);
        }
        List<String> problems = validate(body);
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("these transactions are not valid", problems);
        }
        LocalDate oldest = points.today().minusDays(SpendService.KEEP_DAYS);
        int spends = 0;
        for (ParsedTxn t : body.transactions()) {
            boolean debit = "debit".equals(t.kind());
            MerchantCategoriser.Result c = categoriser.categorise(t.description());
            String category = c.category() == null ? null : c.category().name().toLowerCase(Locale.ROOT);
            String source = c.source().name().toLowerCase(Locale.ROOT);
            Long spendId = null;
            if (debit && !t.date().isBefore(oldest) && !t.date().isAfter(points.today())) {
                spendId = jdbc.sql("""
                        INSERT INTO spend (user_id, wallet_card_id, amount, category, merchant_norm, channel,
                            international, spent_on, source)
                        VALUES (:u, :w, :a, :c, :m, 'offline', :i, :on, 'statement') RETURNING id""")
                        .param("u", userId).param("w", walletCardId).param("a", t.amount())
                        .param("c", category == null ? "other" : category).param("m", c.merchantNorm())
                        .param("i", Boolean.TRUE.equals(t.international())).param("on", t.date())
                        .query(Long.class).single();
                spends++;
            }
            jdbc.sql("""
                    INSERT INTO statement_txn (statement_id, line, txn_date, description, merchant_norm, amount, kind,
                        category, category_source, international, spend_id)
                    VALUES (:s, :l, :d, :desc, :m, :a, :k, :c, :src, :i, :sp)""")
                    .param("s", statementId).param("l", t.line()).param("d", t.date())
                    .param("desc", cut(t.description(), 200)).param("m", c.merchantNorm()).param("a", t.amount())
                    .param("k", t.kind()).param("c", category).param("src", source)
                    .param("i", Boolean.TRUE.equals(t.international())).param("sp", spendId).update();
        }
        jdbc.sql("""
                UPDATE statement SET status = 'ready', layout = :l, needs_check = :n, period_start = :ps,
                    period_end = :pe, parsed_at = now(), error = NULL WHERE id = :id""")
                .param("l", cut(body.layout(), 40)).param("n", Boolean.TRUE.equals(body.needsCheck()))
                .param("ps", body.periodStart()).param("pe", body.periodEnd()).param("id", statementId).update();
        String card = jdbc.sql("SELECT c.name FROM wallet_card w JOIN card c ON c.id = w.card_id WHERE w.id = :w")
                .param("w", walletCardId).query(String.class).single();
        notifications.notify(userId, NotificationService.Type.STATEMENT_READY, card + " statement is ready",
                body.transactions().size() + " transactions read. See what you earned and what you could have "
                        + "earned." + (Boolean.TRUE.equals(body.needsCheck()) ? " Please check them." : ""),
                "/statements/" + statementId, "statement:" + statementId);
        return Map.of("statement_id", statementId, "status", "ready", "spends", spends);
    }

    static List<String> validate(Parsed body) {
        List<String> problems = new ArrayList<>();
        if (body == null || body.transactions() == null) {
            return List.of("transactions: required");
        }
        if (body.transactions().size() > 2000) {
            problems.add("transactions: at most 2,000");
        }
        java.util.Set<Integer> lines = new java.util.HashSet<>();
        for (int i = 0; i < body.transactions().size() && problems.size() < 20; i++) {
            ParsedTxn t = body.transactions().get(i);
            String at = "transactions[" + i + "]";
            if (t.line() == null || !lines.add(t.line())) {
                problems.add(at + ".line: required and unique");
            }
            if (t.date() == null) {
                problems.add(at + ".date: required");
            }
            if (t.description() == null || t.description().isBlank()) {
                problems.add(at + ".description: required");
            }
            if (t.amount() == null || t.amount().signum() <= 0 || t.amount().scale() > 2
                    || t.amount().compareTo(new BigDecimal("10000000")) > 0) {
                problems.add(at + ".amount: rupees above 0, two decimals at most");
            }
            if (!"debit".equals(t.kind()) && !"credit".equals(t.kind())) {
                problems.add(at + ".kind: debit or credit");
            }
        }
        return problems;
    }

    /** The AI service deleted the PDF after parsing (F7-S5). */
    public void fileDeleted(long statementId) {
        if (jdbc.sql("UPDATE statement SET file_deleted_at = coalesce(file_deleted_at, now()) WHERE id = :id")
                .param("id", statementId).update() == 0) {
            throw ApiException.notFound("statement");
        }
    }

    static final String GENERIC_ERROR = "This statement could not be read. Try uploading it again later.";

    /**
     * The AI service's reason for the user, sent just before it fails the job. Only these messages reach the user;
     * a technical failure (timeouts, crashes) shows {@link #GENERIC_ERROR} instead (D9).
     */
    public void failed(long statementId, String message) {
        if (message == null || message.isBlank()) {
            throw ApiException.badRequest("a message is required", List.of("message: required"));
        }
        if (jdbc.sql("UPDATE statement SET error = :e WHERE id = :id AND status = 'parsing'")
                .param("e", cut(message, 300)).param("id", statementId).update() == 0
                && jdbc.sql("SELECT count(*) FROM statement WHERE id = :id").param("id", statementId)
                        .query(Integer.class).single() == 0) {
            throw ApiException.notFound("statement");
        }
    }

    /** When the parse job ends: forget the password; on failure keep the reason for the user. */
    @Override
    public void onJobFinished(Job job) {
        if (!JOB_TYPE.equals(job.type())) {
            return;
        }
        long id = json.read(job.payload()).get("statement_id").asLong();
        redis.delete(passwordKey(id));
        if ("failed".equals(job.status())) {
            jdbc.sql("""
                    UPDATE statement SET status = 'failed', error = coalesce(error, :e)
                    WHERE id = :id AND status = 'parsing'""").param("e", GENERIC_ERROR).param("id", id).update();
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
