package com.pointproof.core.recommend;

import com.pointproof.core.support.ApiException;
import com.pointproof.engine.Category;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Admin: see how a merchant text is categorised, and correct a merchant's category (F5-S2). */
@RestController
public class MerchantAdminController {

    private final MerchantCategoriser categoriser;

    public MerchantAdminController(MerchantCategoriser categoriser) {
        this.categoriser = categoriser;
    }

    public record Lookup(String text, String merchantNorm, String name, String category, String source) {
    }

    public record SetCategory(String category) {
    }

    @GetMapping("/admin/merchants/lookup")
    public Lookup lookup(@RequestParam("q") String text) {
        MerchantCategoriser.Result r = categoriser.categorise(text);
        return new Lookup(text, r.merchantNorm(), r.name(),
                r.category() == null ? null : SpendService.lower(r.category()), SpendService.lower(r.source()));
    }

    @PutMapping("/admin/merchants/{merchantNorm}")
    public Lookup set(@PathVariable String merchantNorm, @RequestBody SetCategory body) {
        List<String> problems = new ArrayList<>();
        if (!merchantNorm.matches("[a-z0-9][a-z0-9-]{0,59}")) {
            problems.add("merchant_norm: lower case letters, digits and dashes");
        }
        Category category = SpendService.parse(Category.class, body.category(), "category", problems);
        if (!problems.isEmpty()) {
            throw ApiException.badRequest("this category is not valid", problems);
        }
        categoriser.set(merchantNorm, category);
        return new Lookup(merchantNorm, merchantNorm, null, SpendService.lower(category), "admin");
    }
}
