package com.pointproof.core.plan;

import com.pointproof.core.plan.TargetService.CardTargets;
import com.pointproof.core.security.CurrentUser;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** F11: milestone and fee waiver progress for each wallet card. Signed-in users only. */
@RestController
public class TargetController {

    private final TargetService targets;

    public TargetController(TargetService targets) {
        this.targets = targets;
    }

    @GetMapping("/api/v1/me/targets")
    public List<CardTargets> list() {
        return targets.list(CurrentUser.id());
    }
}
