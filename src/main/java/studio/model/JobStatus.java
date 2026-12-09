package studio.model;

import io.micronaut.serde.annotation.Serdeable;
import org.jspecify.annotations.Nullable;

/**
 * Status payload for an asynchronous scene generation job.
 */
@Serdeable
public record JobStatus(
    String jobId,
    State state,
    String message,
    @Nullable GuardrailVerdict guardrail,
    @Nullable SceneMetadata scene,
    @Nullable String error
) {
    public enum State {
        QUEUED,
        CHECKING_SAFETY,
        CRAFTING_PROMPT,
        GENERATING_SCENE,
        DECOMPOSING_LAYERS,
        COMPLETED,
        BLOCKED,
        FAILED
    }
}
