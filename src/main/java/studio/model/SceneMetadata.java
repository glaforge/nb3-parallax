package studio.model;

import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Persisted metadata for a 4-layer parallax banana scene stored locally on disk.
 */
@Serdeable
public record SceneMetadata(
    String id,
    String label,
    String title,
    String subtitle,
    String userPrompt,
    String createdAt,
    List<LayerInfo> layers,
    @Nullable GuardrailVerdict guardrail
) {}
