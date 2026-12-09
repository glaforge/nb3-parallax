package studio.model;

import io.micronaut.serde.annotation.Serdeable;

/**
 * Metadata for a single registered parallax layer image.
 */
@Serdeable
public record LayerInfo(
    int index,
    String name,
    double depth,
    int zSep,
    String fileName
) {}
