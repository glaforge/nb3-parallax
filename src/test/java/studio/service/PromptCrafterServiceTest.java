package studio.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.glaforge.gemini.schema.GSchema;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import studio.model.CraftedScenePlan;

class PromptCrafterServiceTest {

    @Test
    void derivesAnnotatedSchemaFromCraftedScenePlanRecord() {
        String json = GSchema.toJson(GSchema.fromClass(CraftedScenePlan.class));
        assertTrue(json.contains("\"additionalProperties\" : false"), json);
        assertTrue(json.contains("\"required\""), json);
        assertTrue(json.contains("\"minItems\" : 4"), json);
        assertTrue(json.contains("\"maxItems\" : 4"), json);
        assertTrue(json.contains("navigation button label"), json);
        assertTrue(json.contains("layerNames"), json);
    }

    @Test
    void enforcesThreeBananasWhenMissingFromPrompt() {
        CraftedScenePlan raw = new CraftedScenePlan(
            "Venice",
            "Venetian Twilight",
            "Canals at dusk",
            "A romantic gondola floating on a quiet Venetian canal at sunset.",
            "",
            List.of("Sky")
        );

        CraftedScenePlan enforced = PromptCrafterService.enforceThreeBananasAndFourLayers(raw, "Venice canals");
        String lower = enforced.scenePrompt().toLowerCase(Locale.ROOT);
        assertTrue(lower.contains("three"), "Prompt must mention three bananas");
        assertTrue(lower.contains("banana"), "Prompt must mention bananas");
        assertEquals(4, enforced.layerNames().size(), "Must always define 4 parallax layer names");
        assertTrue(enforced.decomposePrompt().contains("EXACTLY 4"), "Fallback decompose prompt must request 4 layers");
    }
}
