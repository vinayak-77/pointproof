package com.pointproof.core.plan;

import com.pointproof.core.security.CurrentUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** F12: spending profile, new card advisor and renewal verdict. Signed-in users only. */
@RestController
public class AdvisorController {

    private final ProfileService profiles;
    private final AdvisorService advisor;
    private final VerdictService verdicts;

    public AdvisorController(ProfileService profiles, AdvisorService advisor, VerdictService verdicts) {
        this.profiles = profiles;
        this.advisor = advisor;
        this.verdicts = verdicts;
    }

    @GetMapping("/api/v1/me/profile")
    public ProfileService.Profile profile() {
        return profiles.profile(CurrentUser.id());
    }

    @PutMapping("/api/v1/me/profile")
    public ProfileService.Profile save(@RequestBody ProfileService.Questionnaire body) {
        return profiles.save(CurrentUser.id(), body);
    }

    @DeleteMapping("/api/v1/me/profile")
    public ProfileService.Profile clear() {
        return profiles.clear(CurrentUser.id());
    }

    @GetMapping("/api/v1/me/advisor")
    public AdvisorService.Advice advise() {
        return advisor.advise(CurrentUser.id());
    }

    @GetMapping("/api/v1/me/wallet/{id}/verdict")
    public VerdictService.Verdict verdict(@PathVariable long id) {
        return verdicts.verdict(CurrentUser.id(), id);
    }
}
