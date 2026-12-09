package studio.model;

import io.micronaut.serde.annotation.Serdeable;

/**
 * Request body for {@code POST /api/admin/login}.
 */
@Serdeable
public record AdminLoginRequest(String password) {
}
