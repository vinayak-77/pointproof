package com.pointproof.core.support;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Empties every pipeline table, so each test starts from a clean database inside the shared container. */
public final class DbCleaner {

    private DbCleaner() {
    }

    public static void clean(JdbcClient jdbc) {
        jdbc.sql("""
                TRUNCATE chat_message, chat_conversation, term_chunk, feedback, invite, notification, change_impact, term_change, radar_run, merchant_suggestion, statement_txn, statement, spend_profile, points_lot, spend, merchant_category, account_deletion_log, wallet_card, refresh_token, email_code, app_user, llm_call, golden_example, review_event, review_item, rule_source, rule_set, outbox,
                    source_document, card_source, job, refresh, card RESTART IDENTITY CASCADE""").update();
    }
}
