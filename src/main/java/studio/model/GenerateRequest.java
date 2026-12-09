package studio.model;

import io.micronaut.serde.annotation.Serdeable;

/**
 * Request body for safety check and scene generation endpoints.
 */
@Serdeable
public record GenerateRequest(
    String prompt
) {}
