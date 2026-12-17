package com.pointproof.core.review;

import com.pointproof.core.card.CardRepository;
import com.pointproof.core.support.ApiException;
import com.pointproof.core.support.Json;
import com.pointproof.engine.Category;
import com.pointproof.engine.Channel;
import com.pointproof.engine.PeriodState;
import com.pointproof.engine.Purchase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class GoldenExampleService {

    private final JdbcClient jdbc;
    private final CardRepository cards;
    private final Json json;

    public GoldenExampleService(JdbcClient jdbc, CardRepository cards, Json json) {
        this.jdbc = jdbc;
        this.cards = cards;
        this.json = json;
    }

    public record PurchaseInput(@NotBlank String category, String merchant,
            @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount, @NotNull LocalDate date,
            @NotBlank String channel, boolean international) {
    }

    public record StateInput(Map<String, Long> capUsed, Map<String, BigDecimal> milestoneSpend,
            BigDecimal cycleEligibleSpend, LocalDate cardOpenedOn) {
    }

    public record NewExample(@NotBlank String name, @NotNull @Valid PurchaseInput purchase, StateInput state,
            @NotNull @Min(0) Long expectedUnits, @NotBlank String sourceNote, String createdBy) {
    }

    public record ExampleView(long id, String name, PurchaseInput purchase, StateInput state, long expectedUnits,
            String sourceNote, String createdBy) {
    }

    public List<ExampleView> list(long cardId) {
        cards.find(cardId).orElseThrow(() -> ApiException.notFound("card"));
        return rows(cardId).stream().map(this::view).toList();
    }

    public List<GoldenExample> rows(long cardId) {
        return jdbc.sql("SELECT * FROM golden_example WHERE card_id = :card ORDER BY id").param("card", cardId)
                .query(GoldenExample.class).list();
    }

    public ExampleView create(long cardId, NewExample body) {
        cards.find(cardId).orElseThrow(() -> ApiException.notFound("card"));
        purchase(body.purchase()); // validates category and channel
        try {
            long id = jdbc.sql("""
                    INSERT INTO golden_example (card_id, name, purchase, state, expected_units, source_note, created_by)
                    VALUES (:card, :name, CAST(:purchase AS jsonb), CAST(:state AS jsonb), :expected, :note, :by)
                    RETURNING id""")
                    .param("card", cardId).param("name", body.name()).param("purchase", json.write(body.purchase()))
                    .param("state", json.write(body.state())).param("expected", body.expectedUnits())
                    .param("note", body.sourceNote())
                    .param("by", body.createdBy() == null || body.createdBy().isBlank() ? "admin" : body.createdBy())
                    .query(Long.class).single();
            return view(jdbc.sql("SELECT * FROM golden_example WHERE id = :id").param("id", id)
                    .query(GoldenExample.class).single());
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("a golden example named '" + body.name() + "' already exists for this card");
        }
    }

    public void delete(long id) {
        if (jdbc.sql("DELETE FROM golden_example WHERE id = :id").param("id", id).update() == 0) {
            throw ApiException.notFound("golden example");
        }
    }

    ExampleView view(GoldenExample g) {
        return new ExampleView(g.id(), g.name(), json.read(g.purchase(), PurchaseInput.class),
                json.read(g.state(), StateInput.class), g.expectedUnits(), g.sourceNote(), g.createdBy());
    }

    /** The engine's purchase for a stored example. */
    public static Purchase purchase(PurchaseInput p) {
        return new Purchase(enumValue(Category.class, p.category(), "category"), p.merchant(), p.amount(), p.date(),
                enumValue(Channel.class, p.channel(), "channel"), p.international());
    }

    public static PeriodState state(StateInput s) {
        if (s == null) {
            return PeriodState.empty();
        }
        return new PeriodState(s.capUsed(), s.milestoneSpend(), s.cycleEligibleSpend(), s.cardOpenedOn());
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String field) {
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.badRequest("unknown " + field + ": " + value, List.of(field));
        }
    }
}
