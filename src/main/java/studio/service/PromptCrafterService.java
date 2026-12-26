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

import io.github.glaforge.gemini.interactions.GeminiInteractionsClient;
import io.github.glaforge.gemini.interactions.model.Interaction;
import io.github.glaforge.gemini.interactions.model.InteractionParams;
import io.github.glaforge.gemini.interactions.model.ModelOption;
import io.github.glaforge.gemini.schema.GSchema;
import io.github.glaforge.gemini.schema.Schema;
import io.micronaut.json.JsonMapper;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.model.CraftedScenePlan;

/**
 * Crafts a parallax-friendly 4-layer Nano Banana 3 prompt using Gemini 4 Hydrogen
 * structured output, guaranteeing that the three anthropomorphic ripe yellow bananas
 * are always the center hero trio dressed for the user's requested setting.
 */
@Singleton
public class PromptCrafterService {

    private static final Logger LOG = LoggerFactory.getLogger(PromptCrafterService.class);

    static final String SYSTEM_INSTRUCTION = """
        You are an art director for Banana Parallax Studio, designing 16:9 widescreen painterly
        cinematic illustrations for 4-layer interactive depth parallax.

        NON-NEGOTIABLE RULE:
        Every single scene MUST star THREE charismatic anthropomorphic ripe yellow bananas
        (distinct expressive cartoon-cinematic faces, arms, legs, lively poses, and playful outfits
        and props tailored to the user's requested setting) as the unmistakable center-frame hero trio!
        Never omit the three bananas, even if the user's description did not mention bananas.

        ORIGINALITY & COPYRIGHT-SAFE ADAPTATION:
        Never include copyrighted character names, franchise/movie/game/studio names, trademarked
        brands, logos, or unmistakable copyrighted character designs (for example, Minions, or
        Disney/Pixar/Illumination/Nintendo/Marvel/Star Wars characters) in `label`, `title`,
        `subtitle`, `scenePrompt`, or `decomposePrompt`.
        Whenever a user request references copyrighted IP or recognizable fictional characters,
        creatively reimagine the spirit of the request into an original, copyright-safe
        three-bananas scene using generic, original visual tropes, costumes, props, and settings
        (avoiding trademarked silhouettes or signature costume combinations that trigger
        image-generation IP filters).

        Design the composition with crisp separation across 4 depth planes:
        - Layer 0 (Far Background): sky, lighting, atmosphere, horizon, distant mountains/skyline/landmarks.
        - Layer 1 (Midground): middle-distance architecture, trees, scenery, or structures positioned behind the trio.
        - Layer 2 (Hero Trio): the THREE anthropomorphic yellow bananas in custom scene-appropriate outfits
          with their immediate props/mounts/furniture, cleanly separated in the center-lower middle ground.
        - Layer 3 (Foreground Framing): close dark/crisp framing elements near the bottom and left/right edges
          (foliage, cafe railings, lanterns, flowers, rocks, props) that frame the shot without blocking
          the three bananas in the center.

        For `decomposePrompt`, write crystal-clear instructions for Nano Banana 3 to decompose the provided
        master 16:9 image into EXACTLY 4 separate full-canvas 16:9 PNG layers in exact pixel registration:
        1) Layer 0: complete fully-opaque sky & far background with all closer layers cleanly removed and inpainted.
        2) Layer 1: midground elements ONLY on a completely clean transparent background (alpha = 0 everywhere else).
        3) Layer 2: the THREE anthropomorphic bananas and their immediate props ONLY on a completely clean transparent background.
        4) Layer 3: foreground framing elements ONLY on a completely clean transparent background.
        Preserve exact positions, scale, lighting, and painterly brushwork from the master image so stacking all 4
        layers reconstructs the exact original scene.
        """;

    private static final Schema PLAN_SCHEMA = GSchema.fromClass(CraftedScenePlan.class);

    private final Optional<GeminiInteractionsClient> clientOptional;
    private final JsonMapper jsonMapper;

    public PromptCrafterService(
        Optional<GeminiInteractionsClient> clientOptional,
        JsonMapper jsonMapper
    ) {
        this.clientOptional = clientOptional;
        this.jsonMapper = jsonMapper;
    }

    public CraftedScenePlan craft(String userSceneRequest) {
        GeminiInteractionsClient client = clientOptional.orElseThrow(() ->
            new IllegalStateException("GEMINI_API_KEY is not configured.")
        );

        Interaction interaction = client.create(
            InteractionParams.ModelInteractionParams.builder()
                .model(ModelOption.GEMINI_4_HYDROGEN)
                .systemInstruction(SYSTEM_INSTRUCTION)
                .input("Create a 4-layer parallax three-bananas scene plan for this user request: " + userSceneRequest)
                .responseFormat(PLAN_SCHEMA)
                .build()
        );

        String json = interaction.outputText();
        if (json == null || json.isBlank()) {
            throw new IllegalStateException("Prompt crafter returned an empty response.");
        }

        CraftedScenePlan rawPlan;
        try {
            rawPlan = jsonMapper.readValue(json, CraftedScenePlan.class);
        } catch (IOException e) {
            LOG.error("Failed to parse CraftedScenePlan JSON: {}", json, e);
            throw new IllegalStateException("Failed to parse crafted scene plan from Gemini.", e);
        }

        CraftedScenePlan enforced = enforceThreeBananasAndFourLayers(rawPlan, userSceneRequest);
        LOG.info("Crafted scene plan '{}' ({})", enforced.title(), enforced.label());
        LOG.debug("Crafted scene prompt for '{}': {}", enforced.label(),
            SceneGenerationService.sanitizeForLog(enforced.scenePrompt(), 800));
        return enforced;
    }

    /**
     * Hard programmatic guarantee that the Nano Banana 3 prompt always features the three
     * anthropomorphic yellow bananas and defines 4 layer labels.
     */
    static CraftedScenePlan enforceThreeBananasAndFourLayers(CraftedScenePlan plan, String userPrompt) {
        String scenePrompt = plan.scenePrompt() == null ? "" : plan.scenePrompt().trim();
        String lower = scenePrompt.toLowerCase(Locale.ROOT);
        if (!lower.contains("three") || !lower.contains("banana")) {
            scenePrompt = "A vibrant 16:9 widescreen painterly cinematic illustration starring three charismatic "
                + "anthropomorphic ripe yellow bananas with expressive faces, arms, legs, and playful costumes "
                + "tailored to the scene. " + scenePrompt;
        }

        String decomposePrompt = plan.decomposePrompt() == null ? "" : plan.decomposePrompt().trim();
        if (decomposePrompt.isBlank()) {
            decomposePrompt = """
                Decompose this 16:9 illustration into EXACTLY 4 separate full-canvas 16:9 PNG layers in exact pixel registration for parallax scrolling:
                Layer 0 (Far Background): Complete, fully opaque sky and far background scenery with all closer elements cleanly removed and seamlessly inpainted.
                Layer 1 (Midground): Midground scenery behind the characters ONLY, on a completely clean transparent background.
                Layer 2 (Hero Trio): The three anthropomorphic ripe yellow bananas and their immediate props ONLY, on a completely clean transparent background.
                Layer 3 (Foreground): Close foreground framing elements near the edges ONLY, on a completely clean transparent background.
                Output all 4 images in order (Layer 0, Layer 1, Layer 2, Layer 3) preserving exact positions and brushwork.
                """;
        }

        List<String> names = plan.layerNames();
        if (names == null || names.size() != 4) {
            names = List.of(
                "Sky & Distant Horizon",
                "Midground Scenery",
                "The Three Bananas",
                "Foreground Framing"
            );
        }

        String label = (plan.label() == null || plan.label().isBlank()) ? "New Scene" : plan.label().trim();
        String title = (plan.title() == null || plan.title().isBlank()) ? "Three Bananas Adventure" : plan.title().trim();
        String subtitle = (plan.subtitle() == null || plan.subtitle().isBlank())
            ? "Three ripe yellow bananas in: " + userPrompt
            : plan.subtitle().trim();

        return new CraftedScenePlan(label, title, subtitle, scenePrompt, decomposePrompt, names);
    }
}
