package com.pointproof.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.pointproof.core.card.CardRepository;
import com.pointproof.core.job.JobRepository;
import com.pointproof.core.job.OutboxRepository;
import com.pointproof.core.job.OutboxRow;
import com.pointproof.core.review.RuleSetRepository;
import com.pointproof.core.support.DbCleaner;
import com.pointproof.core.support.TestContainersConfig;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestContainersConfig.class)
@ActiveProfiles("test")
class PipelineSchemaIT {

    @Autowired JdbcClient jdbc;
    @Autowired CardRepository cards;
    @Autowired RuleSetRepository ruleSets;
    @Autowired JobRepository jobs;
    @Autowired OutboxRepository outbox;

    @BeforeEach
    void clean() {
        DbCleaner.clean(jdbc);
    }

    @Test
    void migrationsApply() {
        List<String> tables = jdbc.sql("""
                SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'""")
                .query(String.class).list();
        assertThat(tables).contains("card", "card_source", "source_document", "refresh", "rule_set", "rule_source",
                "review_item", "review_event", "golden_example", "job", "outbox", "llm_call");
    }

    @Test
    void cardSlugIsUnique() {
        cards.insert("demo-bank-gold", "Demo Bank", "Gold", "visa", null);
        assertThatThrownBy(() -> cards.insert("demo-bank-gold", "Demo Bank", "Gold 2", "visa", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void onePublishedRuleSetPerCard() {
        long card = cards.insert("demo-bank-gold", "Demo Bank", "Gold", "visa", null);
        ruleSets.insert(card, 1, "superseded", "{}", 2, null, null, null, null, null);
        ruleSets.insert(card, 2, "published", "{}", 2, null, null, null, null, null);
        assertThatThrownBy(() -> ruleSets.insert(card, 3, "published", "{}", 2, null, null, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void idempotencyKeyIsUnique() {
        jobs.insert("terms.fetch", "fetch:1:1", "{}", null);
        assertThatThrownBy(() -> jobs.insert("terms.fetch", "fetch:1:1", "{}", null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void unpublishedOutboxRowsInIdOrder() {
        long job = jobs.insert("terms.fetch", "fetch:1:1", "{}", null);
        long first = outbox.insert(job, "jobs:terms.fetch");
        long second = outbox.insert(job, "jobs:terms.fetch");
        long third = outbox.insert(job, "jobs:terms.fetch");
        outbox.markPublished(second);

        assertThat(outbox.findUnpublished(10)).extracting(OutboxRow::id).containsExactly(first, third);
    }

    @Test
    void statusValuesAreChecked() {
        long card = cards.insert("demo-bank-gold", "Demo Bank", "Gold", "visa", null);
        assertThatThrownBy(() -> ruleSets.insert(card, 1, "live", "{}", 2, null, null, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
