package com.pointproof.core.review;

import com.pointproof.core.review.GoldenExampleService.ExampleView;
import com.pointproof.core.review.GoldenExampleService.NewExample;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GoldenExampleController {

    private final GoldenExampleService service;

    public GoldenExampleController(GoldenExampleService service) {
        this.service = service;
    }

    @GetMapping("/admin/cards/{cardId}/golden-examples")
    public List<ExampleView> list(@PathVariable long cardId) {
        return service.list(cardId);
    }

    @PostMapping("/admin/cards/{cardId}/golden-examples")
    @ResponseStatus(HttpStatus.CREATED)
    public ExampleView create(@PathVariable long cardId, @Valid @RequestBody NewExample body) {
        return service.create(cardId, body);
    }

    @DeleteMapping("/admin/golden-examples/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.delete(id);
    }
}
