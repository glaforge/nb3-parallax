package studio.model;

import io.micronaut.serde.annotation.Serdeable;
import org.jspecify.annotations.Nullable;

/**
 * Result of the Gemini Decision 1 safety and prompt-injection guardrail check.
 */
@Serdeable
public record GuardrailVerdict(
    boolean allowed,
    double nsfwProbability,
    double injectionProbability,
    double validSceneProbability,
    @Nullable String reason
) {}
