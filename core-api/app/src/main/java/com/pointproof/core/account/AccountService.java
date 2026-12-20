package com.pointproof.core.account;

import com.pointproof.core.beta.Invites;
import com.pointproof.core.support.ApiException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Sign-in, refresh, sign-out and account deletion (F3-S1, F3-S4). No passwords anywhere. */
@Service
public class AccountService {

    private final UserRepository users;
    private final EmailCodes codes;
    private final AccessTokens access;
    private final RefreshTokens refresh;
    private final ObjectProvider<GoogleIdTokens> google;
    private final AuthProperties properties;
    private final Invites invites;

    public AccountService(UserRepository users, EmailCodes codes, AccessTokens access, RefreshTokens refresh,
            ObjectProvider<GoogleIdTokens> google, AuthProperties properties, Invites invites) {
        this.invites = invites;
        this.users = users;
        this.codes = codes;
        this.access = access;
        this.refresh = refresh;
        this.google = google;
        this.properties = properties;
    }

    public void startEmail(String email, String client) {
        String normalised = EmailCodes.normalise(email);
        invites.check(normalised); // R1: before a code is sent, so no email goes to an address not invited
        refuseIfDeleting(normalised);
        codes.start(normalised, client);
    }

    public Session verifyEmail(String email, String code) {
        String normalised = EmailCodes.normalise(email);
        invites.check(normalised);
        refuseIfDeleting(normalised);
        codes.verify(normalised, code);
        return startSession(users.signIn(normalised));
    }

    public Session google(String idToken) {
        GoogleIdTokens verifier = google.getIfAvailable();
        if (verifier == null) {
            throw ApiException.notFound("Google sign-in");
        }
        String email = verifier.verifiedEmail(idToken == null ? "" : idToken)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Google sign-in failed", List.of()));
        invites.check(email);
        refuseIfDeleting(email);
        return startSession(users.signIn(email));
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String token) {
        RefreshTokens.Rotated rotated = refresh.rotate(token);
        AppUser user = users.find(rotated.userId()).filter(AppUser::active)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "sign in again", List.of()));
        if (invites.inviteOnly() && !invites.invited(user.email())) {
            refresh.revokeAll(user.id()); // the invite was removed: this session ends now
            throw new ApiException(HttpStatus.UNAUTHORIZED, "sign in again", List.of());
        }
        return session(user, rotated.next());
    }

    public void signOut(String token) {
        refresh.revoke(token);
    }

    public AppUser me(long userId) {
        return users.find(userId).filter(AppUser::active)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "sign in again", List.of()));
    }

    /** Soft delete now and end every session; {@link AccountPurge} removes the rows after the grace period. */
    @Transactional
    public void delete(long userId) {
        me(userId);
        users.softDelete(userId);
        refresh.revokeAll(userId);
    }

    private void refuseIfDeleting(String email) {
        users.findByEmail(email).filter(u -> !u.active()).ifPresent(u -> {
            throw new ApiException(HttpStatus.CONFLICT,
                    "this account was deleted and is being removed; you can sign up again after it is gone",
                    List.of("removed by " + u.deletedAt().plusDays(properties.deletionGraceDays() + 1L)
                            .toLocalDate()));
        });
    }

    private Session startSession(AppUser user) {
        return session(user, refresh.startFamily(user.id()));
    }

    private Session session(AppUser user, RefreshTokens.Issued next) {
        AccessTokens.Issued token = access.issue(user.id());
        return new Session(token.token(), at(token.expiresAt()), next.token(), at(next.expiresAt()),
                Session.Me.of(user));
    }

    private static OffsetDateTime at(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }
}
