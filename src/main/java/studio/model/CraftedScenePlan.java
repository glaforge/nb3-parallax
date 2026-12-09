package studio.model;

import io.github.glaforge.gemini.schema.JsonSchema;
import io.micronaut.serde.annotation.Serdeable;
import java.util.List;

/**
 * Structured scene plan produced before calling Nano Banana 3, guaranteeing
 * the three bananas and four clean parallax depth planes.
 */
@Serdeable
@JsonSchema(
    description = "Structured 4-layer banana parallax scene plan",
    additionalProperties = JsonSchema.AdditionalProperties.FALSE
)
public record CraftedScenePlan(
    @JsonSchema(
        description = "Short 2-3 word navigation button label (e.g. 'Tokyo Neon', 'Alpine Express')",
        required = true
    )
    String label,
    @JsonSchema(
        description = "Evocative 2-6 word title for the scene",
        required = true
    )
    String title,
    @JsonSchema(
        description = "Concise one-line cinematic subtitle referencing the three bananas and the setting",
        required = true
    )
    String subtitle,
    @JsonSchema(
        description = "Rich 16:9 widescreen painterly image generation prompt starring the three anthropomorphic yellow bananas and clearly describing all 4 parallax depth planes",
        required = true
    )
    String scenePrompt,
    @JsonSchema(
        description = "Explicit 4-layer full-canvas registered PNG decomposition instructions for Nano Banana 3",
        required = true
    )
    String decomposePrompt,
    @JsonSchema(
        description = "Exactly 4 concise human-readable names for Layer 0 (far) through Layer 3 (foreground)",
        required = true,
        minItems = 4,
        maxItems = 4
    )
    List<String> layerNames
) {}
