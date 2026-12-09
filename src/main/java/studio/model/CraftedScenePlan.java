package studio.model;

import io.micronaut.serde.annotation.Serdeable;
import java.util.List;

/**
 * Structured scene plan produced before calling Nano Banana 3, guaranteeing
 * the three bananas and four clean parallax depth planes.
 */
@Serdeable
public record CraftedScenePlan(
    String label,
    String title,
    String subtitle,
    String scenePrompt,
    String decomposePrompt,
    List<String> layerNames
) {}
