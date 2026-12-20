package com.pointproof.core.beta;

import com.pointproof.core.security.ClientAddress;
import com.pointproof.core.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** R1: feedback in (from visitors and users) and the admin's invite and feedback lists. */
@RestController
public class BetaController {

    private final Feedback feedback;
    private final Invites invites;

    public BetaController(Feedback feedback, Invites invites) {
        this.feedback = feedback;
        this.invites = invites;
    }

    public record NewFeedback(String page, String message) {
    }

    /** A visitor on a public page; the web server sends the visitor's address with its token. */
    @PostMapping("/api/v1/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> fromVisitor(@RequestBody NewFeedback body, HttpServletRequest request) {
        return Map.of("id", feedback.create(null, "client:" + ClientAddress.of(request), body.page(), body.message()));
    }

    @PostMapping("/api/v1/me/feedback")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> fromUser(@RequestBody NewFeedback body) {
        long user = CurrentUser.id();
        return Map.of("id", feedback.create(user, "user:" + user, body.page(), body.message()));
    }

    @GetMapping("/admin/feedback")
    public List<Feedback.Item> list(@RequestParam(required = false) String status) {
        return feedback.list(status);
    }

    public record Close(@NotBlank String reviewer) {
    }

    @PostMapping("/admin/feedback/{id}/close")
    public Feedback.Item close(@PathVariable long id, @Valid @RequestBody Close body) {
        return feedback.close(id, body.reviewer());
    }

    public record InviteList(boolean inviteOnly, List<Invites.Invite> invites) {
    }

    @GetMapping("/admin/invites")
    public InviteList invites() {
        return new InviteList(invites.inviteOnly(), invites.list());
    }

    public record NewInvite(String email, String invitedBy, String note) {
    }

    @PostMapping("/admin/invites")
    @ResponseStatus(HttpStatus.CREATED)
    public Invites.Invite invite(@RequestBody NewInvite body) {
        return invites.add(body.email(), body.invitedBy(), body.note());
    }

    @DeleteMapping("/admin/invites/{email}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void uninvite(@PathVariable String email) {
        invites.remove(email);
    }
}
