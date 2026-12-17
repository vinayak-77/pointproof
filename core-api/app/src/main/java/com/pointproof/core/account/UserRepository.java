package com.pointproof.core.account;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class UserRepository {

    private final JdbcClient jdbc;

    public UserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Finds the account for this email or creates it, and records the sign-in. Email must already be lower case. */
    public AppUser signIn(String email) {
        return jdbc.sql("""
                INSERT INTO app_user (email, last_sign_in_at) VALUES (:email, now())
                ON CONFLICT (email) DO UPDATE SET last_sign_in_at = now()
                RETURNING id, email, created_at, last_sign_in_at, deleted_at""")
                .param("email", email).query(AppUser.class).single();
    }

    public Optional<AppUser> findByEmail(String email) {
        return jdbc.sql("SELECT id, email, created_at, last_sign_in_at, deleted_at FROM app_user WHERE email = :email")
                .param("email", email).query(AppUser.class).optional();
    }

    public Optional<AppUser> find(long id) {
        return jdbc.sql("SELECT id, email, created_at, last_sign_in_at, deleted_at FROM app_user WHERE id = :id")
                .param("id", id).query(AppUser.class).optional();
    }

    public void softDelete(long id) {
        jdbc.sql("UPDATE app_user SET deleted_at = now() WHERE id = :id AND deleted_at IS NULL").param("id", id)
                .update();
    }
}
