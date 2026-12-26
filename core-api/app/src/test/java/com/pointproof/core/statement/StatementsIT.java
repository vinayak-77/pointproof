package com.pointproof.core.statement;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.job.JobLifecycleService;
import com.pointproof.core.support.Accounts;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Fixtures;
import com.pointproof.core.support.MemoryStatementStore;
import com.pointproof.core.support.Redis;
import com.pointproof.core.support.TestAuthConfig.CapturingEmailSender;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import com.pointproof.core.points.PointsService;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/** F7: statement upload, the parsed transactions coming back, corrections and the missed-rewards report. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class StatementsIT {

    static final String PASSWORD = "ASHA0412-secret";

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired CapturingEmailSender mail;
    @Autowired MemoryStatementStore store;
    @Autowired JobLifecycleService lifecycle;
    @Autowired PointsService points;
    TestHttp http;
    String asha;
    String ravi;
    long gold;
    LocalDate today;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        Redis.flush(redis);
        store.objects.clear();
        http = new TestHttp(port);
        Accounts accounts = new Accounts(http, mail);
        asha = accounts.token("asha@example.com");
        ravi = accounts.token("ravi@example.com");
        card("demo-bank-gold", "Demo Bank Gold", "demo-bank-gold.json");
        card("demo-cashback", "Demo Cashback", "demo-cashback.json");
        gold = wallet(asha, "demo-bank-gold");
        today = points.today();
    }

    @Test
    void anUploadIsStoredQueuedAndThePasswordNeverReachesTheDatabase() {
        HttpResponse<String> r = upload(asha, gold, pdf("one"), PASSWORD);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        JsonNode s = Accounts.json(r);
        long id = s.get("id").asLong();
        assertThat(s.get("status").asString()).isEqualTo("parsing");
        assertThat(s.get("card").get("name").asString()).isEqualTo("Demo Bank Gold");
        assertThat(store.objects).containsKey("statements/" + id + ".pdf");

        Map<String, Object> job = jdbc.sql("SELECT type, payload::text AS payload FROM job").query().singleRow();
        assertThat(job.get("type")).isEqualTo("statement.parse");
        assertThat((String) job.get("payload")).contains("\"has_password\": true").doesNotContain(PASSWORD);
        assertThat(redis.opsForValue().get("statement:password:" + id)).isEqualTo(PASSWORD);
        assertThat(redis.getExpire("statement:password:" + id)).isBetween(1L, 3600L);
        // No text column of any table holds the password.
        List<String> dump = jdbc.sql("""
                SELECT row_to_json(t)::text FROM (SELECT * FROM statement) t
                UNION ALL SELECT row_to_json(j)::text FROM job j
                UNION ALL SELECT row_to_json(o)::text FROM outbox o""").query(String.class).list();
        assertThat(String.join("\n", dump)).doesNotContain(PASSWORD);

        HttpResponse<String> again = upload(asha, gold, pdf("one"), null);
        assertThat(again.statusCode()).isEqualTo(200);
        assertThat(Accounts.json(again).get("id").asLong()).isEqualTo(id);
        assertThat(jdbc.sql("SELECT count(*) FROM job").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void uploadsAreCheckedAndPrivate() {
        HttpResponse<String> notPdf = upload(asha, gold, "hello".getBytes(StandardCharsets.UTF_8), null);
        assertThat(notPdf.statusCode()).isEqualTo(400);
        assertThat(notPdf.body()).contains("this is not a PDF");
        assertThat(upload(ravi, gold, pdf("two"), null).statusCode()).isEqualTo(404);
        assertThat(upload(null, gold, pdf("two"), null).statusCode()).isEqualTo(401);

        long id = Accounts.json(upload(asha, gold, pdf("two"), null)).get("id").asLong();
        assertThat(http.get("/api/v1/me/statements/" + id, ravi).statusCode()).isEqualTo(404);
        assertThat(Accounts.json(http.get("/api/v1/me/statements", ravi))).isEmpty();
        assertThat(Accounts.json(http.get("/api/v1/me/statements", asha))).hasSize(1);
        assertThat(http.post("/internal/statements/" + id + "/parsed", asha, "{}").statusCode()).isEqualTo(403);
    }

    @Test
    void parsedTransactionsAreCategorisedAddedAsSpendsAndTheUserIsTold() {
        long id = Accounts.json(upload(asha, gold, pdf("three"), PASSWORD)).get("id").asLong();
        HttpResponse<String> r = parsed(id, List.of(
                txn(1, today.minusDays(5), "STARBUCKS COFFEE MUMBAI", "1500.00", "debit"),
                txn(2, today.minusDays(4), "XYZ HARDWARE STORE", "10000.00", "debit"),
                txn(3, today.minusDays(2), "STARBUCKS COFFEE REFUND", "200.00", "credit")));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        assertThat(Accounts.json(r).get("spends").asInt()).isEqualTo(2);

        JsonNode detail = Accounts.json(http.get("/api/v1/me/statements/" + id, asha));
        assertThat(detail.get("statement").get("status").asString()).isEqualTo("ready");
        assertThat(detail.get("statement").get("layout").asString()).isEqualTo("demo-bank");
        JsonNode txns = detail.get("transactions");
        assertThat(txns).hasSize(3);
        assertThat(txns.get(0).get("category").asString()).isEqualTo("dining");
        assertThat(txns.get(0).get("category_source").asString()).isEqualTo("dictionary");
        assertThat(txns.get(1).get("category").isNull()).isTrue();
        assertThat(txns.get(1).get("category_source").asString()).isEqualTo("unknown");

        List<Map<String, Object>> spends = jdbc.sql("SELECT category, source, amount FROM spend ORDER BY spent_on")
                .query().listOfRows();
        assertThat(spends).extracting(m -> m.get("category")).containsExactly("dining", "other");
        assertThat(spends).extracting(m -> m.get("source")).containsOnly("statement");

        JsonNode note = Accounts.json(http.get("/api/v1/me/notifications", asha)).get("items").get(0);
        assertThat(note.get("type").asString()).isEqualTo("STATEMENT_READY");
        assertThat(note.get("link").asString()).isEqualTo("/statements/" + id);

        // A redelivered callback changes nothing.
        assertThat(Accounts.json(parsed(id, List.of())).get("repeated").asBoolean()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM spend").query(Integer.class).single()).isEqualTo(2);

        // The parse job ends: the password is forgotten and the file deletion is recorded.
        long jobId = jdbc.sql("SELECT job_id FROM statement WHERE id = :id").param("id", id).query(Long.class).single();
        lifecycle.start(jobId);
        lifecycle.succeed(jobId, "{}");
        assertThat(redis.hasKey("statement:password:" + id)).isFalse();
        assertThat(http.post("/internal/statements/" + id + "/file-deleted", TestHttp.SERVICE, "").statusCode())
                .isEqualTo(204);
        assertThat(Accounts.json(http.get("/api/v1/me/statements/" + id, asha)).get("statement").get("file_deleted")
                .asBoolean()).isTrue();
    }

    @Test
    void aFailedParseShowsWhyAndTheSameFileCanBeTriedAgain() {
        long id = Accounts.json(upload(asha, gold, pdf("four"), "wrong")).get("id").asLong();
        long jobId = jdbc.sql("SELECT job_id FROM statement WHERE id = :id").param("id", id).query(Long.class).single();
        lifecycle.start(jobId);
        assertThat(http.post("/internal/statements/" + id + "/failed", TestHttp.SERVICE,
                "{\"message\": \"The PDF password is wrong. Upload it again with the right password.\"}")
                .statusCode()).isEqualTo(204);
        lifecycle.failAttempt(jobId, "PermanentError: wrong password", false);

        JsonNode s = Accounts.json(http.get("/api/v1/me/statements/" + id, asha)).get("statement");
        assertThat(s.get("status").asString()).isEqualTo("failed");
        assertThat(s.get("error").asString()).startsWith("The PDF password is wrong");
        assertThat(redis.hasKey("statement:password:" + id)).isFalse();

        // A technical failure shows a general message, never the worker's error text.
        long other = Accounts.json(upload(asha, gold, pdf("four-b"), null)).get("id").asLong();
        long otherJob = jdbc.sql("SELECT job_id FROM statement WHERE id = :id").param("id", other)
                .query(Long.class).single();
        lifecycle.start(otherJob);
        lifecycle.failAttempt(otherJob, "ConnectError: core-api:8080 refused", false);
        assertThat(Accounts.json(http.get("/api/v1/me/statements/" + other, asha)).get("statement").get("error")
                .asString()).isEqualTo(StatementService.GENERIC_ERROR);

        HttpResponse<String> again = upload(asha, gold, pdf("four"), PASSWORD);
        assertThat(again.statusCode()).isEqualTo(201);
        assertThat(Accounts.json(again).get("id").asLong()).isNotEqualTo(id);
    }

    @Test
    void aCorrectionChangesTheTransactionAndItsSpendAndSuggestsTheMerchant() {
        long id = Accounts.json(upload(asha, gold, pdf("five"), null)).get("id").asLong();
        parsed(id, List.of(txn(1, today.minusDays(3), "XYZ HARDWARE STORE", "2500.00", "debit")));
        long txnId = Accounts.json(http.get("/api/v1/me/statements/" + id, asha)).get("transactions").get(0)
                .get("id").asLong();

        assertThat(http.patch("/api/v1/me/statements/" + id + "/transactions/" + txnId, asha,
                "{\"category\": \"nonsense\"}").statusCode()).isEqualTo(400);
        JsonNode fixed = Accounts.json(http.patch("/api/v1/me/statements/" + id + "/transactions/" + txnId, asha,
                "{\"category\": \"shopping\"}"));
        assertThat(fixed.get("category").asString()).isEqualTo("shopping");
        assertThat(fixed.get("category_source").asString()).isEqualTo("user");
        assertThat(jdbc.sql("SELECT category FROM spend").query(String.class).single()).isEqualTo("shopping");
        assertThat(jdbc.sql("SELECT category FROM merchant_suggestion").query(String.class).single())
                .isEqualTo("shopping");
        assertThat(http.patch("/api/v1/me/statements/" + id + "/transactions/" + txnId, ravi,
                "{\"category\": \"dining\"}").statusCode()).isEqualTo(404);
    }

    @Test
    void theReportComparesWhatTheCardEarnedWithTheBestWalletCardPerPurchase() {
        wallet(asha, "demo-cashback");
        long id = Accounts.json(upload(asha, gold, pdf("six"), null)).get("id").asLong();
        assertThat(Accounts.json(http.get("/api/v1/me/statements/" + id + "/report", asha)).get("message")
                .asString()).contains("once the statement has been read");
        parsed(id, List.of(
                txn(1, today.minusDays(5), "STARBUCKS COFFEE MUMBAI", "1500.00", "debit"),
                txn(2, today.minusDays(4), "XYZ HARDWARE STORE", "10000.00", "debit"),
                txn(3, today.minusDays(2), "STARBUCKS COFFEE REFUND", "200.00", "credit")));

        JsonNode report = Accounts.json(http.get("/api/v1/me/statements/" + id + "/report", asha));
        // Gold: Starbucks ₹1,500 is dining: 10 full ₹150 blocks x 4 = 40 base + 160 bonus = 200 points x 0.20 = ₹40.
        // The hardware store (unknown, so "other") ₹10,000: 66 blocks x 4 = 264 points = ₹52.80. Earned ₹92.80.
        // Demo Cashback counts 1 point per ₹100 of the cycle total: ₹1,500 -> 15 (₹15), then ₹11,500 -> 115 (₹100).
        // Best per purchase: ₹40 (Gold) + ₹100 (Cashback) = ₹140, ₹47.20 more. The ₹200 refund earns nothing.
        assertThat(report.get("spent").decimalValue()).isEqualByComparingTo("11500");
        assertThat(report.get("earned").decimalValue()).isEqualByComparingTo("92.80");
        assertThat(report.get("best_possible").decimalValue()).isEqualByComparingTo("140");
        assertThat(report.get("gap").decimalValue()).isEqualByComparingTo("47.20");
        JsonNode other = report.get("categories").get(0);
        assertThat(other.get("category").asString()).isEqualTo("other");
        assertThat(other.get("gap").decimalValue()).isEqualByComparingTo("47.20");
        assertThat(other.get("best_card").asString()).isEqualTo("Demo Cashback");
        assertThat(report.get("categories").get(1).get("best_card").asString()).isEqualTo("Demo Bank Gold");
        assertThat(report.get("cards").get(0).get("total").decimalValue()).isEqualByComparingTo("115");
        assertThat(report.get("summary").asString()).isEqualTo("Demo Bank Gold earned ₹92.80. Using your best card "
                + "for each purchase would have earned ₹140.00, ₹47.20 more.");
    }

    // ---- helpers ----

    static byte[] pdf(String marker) {
        return ("%PDF-1.7\n% test statement " + marker + "\n%%EOF\n").getBytes(StandardCharsets.US_ASCII);
    }

    static Map<String, Object> txn(int line, LocalDate date, String description, String amount, String kind) {
        return Map.of("line", line, "date", date.toString(), "description", description, "amount", amount,
                "kind", kind, "international", false);
    }

    HttpResponse<String> parsed(long id, List<Map<String, Object>> txns) {
        String body = new tools.jackson.databind.json.JsonMapper().writeValueAsString(Map.of("layout", "demo-bank",
                "needs_check", false, "period_start", today.minusDays(30).toString(), "period_end", today.toString(),
                "transactions", txns));
        return http.post("/internal/statements/" + id + "/parsed", TestHttp.SERVICE, body);
    }

    HttpResponse<String> upload(String token, long walletCardId, byte[] file, String password) {
        String boundary = "----pp" + System.nanoTime();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        part(out, boundary, "wallet_card_id", null, String.valueOf(walletCardId).getBytes(StandardCharsets.UTF_8));
        if (password != null) {
            part(out, boundary, "password", null, password.getBytes(StandardCharsets.UTF_8));
        }
        part(out, boundary, "file", "statement.pdf", file);
        out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me/statements"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void part(ByteArrayOutputStream out, String boundary, String name, String filename, byte[] data) {
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\""
                + (filename == null ? "" : "; filename=\"" + filename + "\"\r\nContent-Type: application/pdf")
                + "\r\n\r\n";
        out.writeBytes(head.getBytes(StandardCharsets.UTF_8));
        out.writeBytes(data);
        out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    void card(String slug, String name, String rulesFile) {
        long card = jdbc.sql("""
                INSERT INTO card (slug, issuer, name, network) VALUES (:s, 'Demo Bank', :n, 'visa') RETURNING id""")
                .param("s", slug).param("n", name).query(Long.class).single();
        jdbc.sql("""
                INSERT INTO rule_set (card_id, version, status, rules, schema_version, published_at, published_by)
                VALUES (:card, 1, 'published', CAST(:rules AS jsonb), 2, now(), 'vinayak')""")
                .param("card", card).param("rules", Fixtures.example(rulesFile)).update();
    }

    long wallet(String token, String slug) {
        return Accounts.json(http.post("/api/v1/me/wallet", token, "{\"card_slug\": \"" + slug + "\"}")).get("id")
                .asLong();
    }
}
