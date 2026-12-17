package com.pointproof.core.account;

import com.pointproof.core.security.ClientAddress;
import com.pointproof.core.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in endpoints are for the web app's server only (web token): it keeps the tokens in httpOnly cookies, so the
 * browser never sees them in JavaScript. {@code /api/v1/me} takes the user's access token.
 */
@RestController
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    public record EmailStart(@NotBlank String email) {
    }

    public record EmailVerify(@NotBlank String email, @NotBlank String code) {
    }

    public record GoogleSignIn(@NotBlank String idToken) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    @PostMapping("/api/v1/auth/email/start")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void startEmail(@Valid @RequestBody EmailStart body, HttpServletRequest request) {
        accounts.startEmail(body.email(), ClientAddress.of(request));
    }

    @PostMapping("/api/v1/auth/email/verify")
    public Session verifyEmail(@Valid @RequestBody EmailVerify body) {
        return accounts.verifyEmail(body.email(), body.code());
    }

    @PostMapping("/api/v1/auth/google")
    public Session google(@Valid @RequestBody GoogleSignIn body) {
        return accounts.google(body.idToken());
    }

    @PostMapping("/api/v1/auth/refresh")
    public Session refresh(@Valid @RequestBody RefreshRequest body) {
        return accounts.refresh(body.refreshToken());
    }

    @PostMapping("/api/v1/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest body) {
        accounts.signOut(body.refreshToken());
    }

    @GetMapping("/api/v1/me")
    public Session.Me me() {
        return Session.Me.of(accounts.me(CurrentUser.id()));
    }

    @DeleteMapping("/api/v1/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete() {
        accounts.delete(CurrentUser.id());
    }
}
