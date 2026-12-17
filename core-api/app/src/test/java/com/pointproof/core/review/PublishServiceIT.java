package com.pointproof.core.review;

import static org.assertj.core.api.Assertions.assertThat;

import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.Drafts;
import com.pointproof.core.support.TestContainersConfig;
import com.pointproof.core.support.TestHttp;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Golden examples from the F1 worked examples on schema/examples/demo-bank-gold.json. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class PublishServiceIT {

    static final String PUBLISH = "{\"reviewer\": \"vinayak\"}";

    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    TestHttp http;
    Drafts drafts;

    @BeforeEach
    void setUp() {
        DbCleaner.clean(jdbc);
        http = new TestHttp(port);
        drafts = new Drafts(jdbc, http);
    }

    void golden(String name, String category, String state, long expected) {
        String body = """
                {"name": "%s", "purchase": {"category": "%s", "merchant": "demo-merchant", "amount": 1500,
                 "date": "2027-01-15", "channel": "offline", "international": false}, %s
                 "expected_units": %d, "source_note": "F1 worked example"}"""
                .formatted(name, category, state == null ? "" : "\"state\": " + state + ",", expected);
        HttpResponse<String> r = http.post("/admin/cards/" + drafts.cardId + "/golden-examples", TestHttp.ADMIN, body);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
    }

    void threeGoldenExamples(long diningCappedExpected) {
        golden("shopping 1500", "shopping", null, 40);
        golden("dining 1500", "dining", null, 200);
        golden("dining 1500 near cap", "dining", "{\"cap_used\": {\"dining-cap\": 2400}}", diningCappedExpected);
    }

    long reviewedDraft() {
        long id = drafts.create(Drafts.exampleWithoutCitations());
        drafts.approveAll(id);
        return id;
    }

    HttpResponse<String> publish(long id) {
        return http.post("/admin/review/drafts/" + id + "/publish", TestHttp.ADMIN, PUBLISH);
    }

    String status(long id) {
        return jdbc.sql("SELECT status FROM rule_set WHERE id = :id").param("id", id).query(String.class).single();
    }

    @Test
    void openItemsBlockPublishing() {
        long id = drafts.create(Drafts.exampleWithoutCitations());
        threeGoldenExamples(140);

        HttpResponse<String> response = publish(id);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("open_item_ids");
        assertThat(status(id)).isEqualTo("in_review");
    }

    @Test
    void fewerThanThreeGoldenExamplesBlockPublishing() {
        long id = reviewedDraft();
        golden("shopping 1500", "shopping", null, 40);
        golden("dining 1500", "dining", null, 200);

        HttpResponse<String> response = publish(id);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("at least 3 golden examples");
    }

    @Test
    void aWrongExpectedValueIsNamedAndNothingIsPublished() {
        long id = reviewedDraft();
        threeGoldenExamples(150); // the engine says 140

        HttpResponse<String> response = publish(id);

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(response.body()).contains("dining 1500 near cap").contains("\"expected\":150")
                .contains("\"actual\":140").contains("dining-cap");
        assertThat(status(id)).isEqualTo("in_review");
    }

    @Test
    void allPassingPublishesAndSupersedesThePreviousVersion() {
        threeGoldenExamples(140);
        long first = reviewedDraft();
        assertThat(publish(first).statusCode()).isEqualTo(200);
        long second = reviewedDraft();

        HttpResponse<String> response = publish(second);

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(status(first)).isEqualTo("superseded");
        assertThat(status(second)).isEqualTo("published");
        assertThat(jdbc.sql("SELECT published_by FROM rule_set WHERE id = :id").param("id", second)
                .query(String.class).single()).isEqualTo("vinayak");
        assertThat(jdbc.sql("SELECT count(*) FROM review_event WHERE action = 'publish'").query(Integer.class)
                .single()).isEqualTo(2);
        assertThat(publish(first).statusCode()).isEqualTo(409);
    }

    @Test
    void twoPublishesAtOnceLeaveExactlyOnePublished() throws Exception {
        threeGoldenExamples(140);
        long a = reviewedDraft();
        long b = reviewedDraft();
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Integer> codes;
        try {
            List<Callable<Integer>> tasks = List.of(
                    () -> { barrier.await(); return publish(a).statusCode(); },
                    () -> { barrier.await(); return publish(b).statusCode(); });
            codes = pool.invokeAll(tasks).stream().map(f -> {
                try {
                    return f.get();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).toList();
        } finally {
            pool.shutdown();
        }

        assertThat(codes).contains(200);
        assertThat(codes).allMatch(c -> c == 200 || c == 409);
        assertThat(jdbc.sql("SELECT count(*) FROM rule_set WHERE status = 'published'").query(Integer.class)
                .single()).isEqualTo(1);
    }

    @Test
    void publicEndpointReturnsOnlyThePublishedVersion() {
        assertThat(http.get("/api/v1/cards/demo-bank-gold/rules", null).statusCode()).isEqualTo(404);
        threeGoldenExamples(140);
        long published = reviewedDraft();
        publish(published);
        reviewedDraft(); // a newer draft, not published

        HttpResponse<String> response = http.get("/api/v1/cards/demo-bank-gold/rules", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"version\":1").contains("\"card\":\"demo-bank-gold\"");
    }
}
