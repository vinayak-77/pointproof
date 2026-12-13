package com.pointproof.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class RewardRulesSchemaTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private static Schema schema;

    @BeforeAll
    static void loadSchema() {
        try (InputStream in = Files.newInputStream(Fixtures.schemaDir().resolve("reward-rules.schema.json"))) {
            schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void demoBankGoldIsValid() {
        assertThat(validate(fixture("demo-bank-gold.json"))).isEmpty();
    }

    @Test
    void demoCashbackIsValid() {
        assertThat(validate(fixture("demo-cashback.json"))).isEmpty();
    }

    @Test
    void demoPercentBackIsValid() {
        assertThat(validate(fixture("demo-percent-back.json"))).isEmpty();
    }

    @Test
    void multiplierFactorZeroIsRejected() {
        ObjectNode gold = gold();
        ((ObjectNode) gold.get("accelerators").get(0).get("earn")).put("factor", 0);
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void ruleWithoutKeyIsRejected() {
        ObjectNode gold = gold();
        ((ObjectNode) gold.get("earn")).remove("key");
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void unknownCategoryIsRejected() {
        ObjectNode gold = gold();
        ObjectNode when = (ObjectNode) gold.get("exclusions").get(0).get("when");
        when.set("categories", MAPPER.createArrayNode().add("petrol"));
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void unknownFieldIsRejected() {
        ObjectNode gold = gold();
        ((ObjectNode) gold.get("earn")).put("bonus", 1);
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void emptyConditionIsRejected() {
        ObjectNode gold = gold();
        ((ObjectNode) gold.get("exclusions").get(0)).set("when", MAPPER.createObjectNode());
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void nestedAnyIsRejected() {
        ObjectNode gold = gold();
        JsonNode nested = MAPPER.readTree("{\"any\": [{\"any\": [{\"categories\": [\"dining\"]}]}]}");
        ((ObjectNode) gold.get("accelerators").get(0)).set("when", nested);
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void windowWithoutDaysIsRejected() {
        ObjectNode gold = gold();
        ArrayNode milestones = (ArrayNode) gold.get("milestones");
        ((ObjectNode) milestones.get(2)).remove("window_days");
        assertThat(validate(gold)).isNotEmpty();
    }

    @Test
    void pointsCardWithoutRedemptionIsRejected() {
        ObjectNode gold = gold();
        gold.remove("redemption");
        assertThat(validate(gold)).isNotEmpty();
    }

    private static ObjectNode gold() {
        return (ObjectNode) fixture("demo-bank-gold.json");
    }

    private static JsonNode fixture(String fileName) {
        return MAPPER.readTree(Fixtures.read(fileName));
    }

    private static List<Error> validate(JsonNode document) {
        return schema.validate(document);
    }
}
