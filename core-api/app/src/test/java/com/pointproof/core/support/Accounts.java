package com.pointproof.core.support;

import java.net.http.HttpResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Signs a test user in through the real email-code flow and returns the session JSON (F3). */
public final class Accounts {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final TestHttp http;
    private final TestAuthConfig.CapturingEmailSender mail;

    public Accounts(TestHttp http, TestAuthConfig.CapturingEmailSender mail) {
        this.http = http;
        this.mail = mail;
    }

    public HttpResponse<String> start(String email) {
        return http.post("/api/v1/auth/email/start", TestHttp.WEB, "{\"email\": \"" + email + "\"}");
    }

    public HttpResponse<String> verify(String email, String code) {
        return http.post("/api/v1/auth/email/verify", TestHttp.WEB,
                "{\"email\": \"" + email + "\", \"code\": \"" + code + "\"}");
    }

    public JsonNode signIn(String email) {
        start(email);
        HttpResponse<String> r = verify(email, mail.lastCode(email.toLowerCase()));
        if (r.statusCode() != 200) {
            throw new IllegalStateException("sign-in failed: " + r.statusCode() + " " + r.body());
        }
        return json(r);
    }

    /** The access token of a fresh session. */
    public String token(String email) {
        return signIn(email).get("access_token").asString();
    }

    public static JsonNode json(HttpResponse<String> r) {
        return JSON.readTree(r.body());
    }
}
