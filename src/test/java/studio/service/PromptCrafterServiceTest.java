/*
 * Copyright 2026 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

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

    @Test
    void systemInstructionMandatesCopyrightSafeAdaptation() {
        String lower = PromptCrafterService.SYSTEM_INSTRUCTION.toLowerCase(Locale.ROOT);
        assertTrue(lower.contains("copyright"), "System instruction should address copyrighted IP");
        assertTrue(lower.contains("trademark"), "System instruction should address trademarked brands/designs");
        assertTrue(lower.contains("original"), "System instruction should instruct original reimagining");
    }
}
