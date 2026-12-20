package com.pointproof.core.recommend;

import com.pointproof.core.beta.UserLimits;
import com.pointproof.core.recommend.RecommendService.Ask;
import com.pointproof.core.recommend.RecommendService.Recommendation;
import com.pointproof.core.recommend.SpendService.NewSpend;
import com.pointproof.core.recommend.SpendService.Spend;
import com.pointproof.core.security.CurrentUser;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** F5: the best card for a purchase, and the spends that feed its limits. Signed-in users only. */
@RestController
public class RecommendController {

    private final RecommendService recommend;
    private final SpendService spends;
    private final UserLimits limits;

    public RecommendController(RecommendService recommend, SpendService spends, UserLimits limits) {
        this.limits = limits;
        this.recommend = recommend;
        this.spends = spends;
    }

    /** A question, not a change: POST only because the purchase is a body. Nothing is stored. */
    @PostMapping("/api/v1/me/recommend")
    public Recommendation recommend(@RequestBody Ask body) {
        long user = CurrentUser.id();
        limits.recommend(user);
        return recommend.recommend(user, body);
    }

    @GetMapping("/api/v1/me/spends")
    public List<Spend> list() {
        return spends.list(CurrentUser.id());
    }

    @PostMapping("/api/v1/me/spends")
    @ResponseStatus(HttpStatus.CREATED)
    public Spend record(@RequestBody NewSpend body) {
        return spends.record(CurrentUser.id(), body);
    }

    @DeleteMapping("/api/v1/me/spends/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) {
        spends.remove(CurrentUser.id(), id);
    }
}
