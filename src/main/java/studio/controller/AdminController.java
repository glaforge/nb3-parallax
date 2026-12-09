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

package studio.controller;

import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import java.util.List;
import java.util.Map;
import studio.model.AdminLoginRequest;
import studio.model.SceneMetadata;
import studio.service.AdminAuthService;
import studio.service.SceneStorageService;

/**
 * Password-protected admin API for scene management.
 */
@Controller("/api/admin")
public class AdminController {

    private final AdminAuthService authService;
    private final SceneStorageService storageService;

    public AdminController(AdminAuthService authService, SceneStorageService storageService) {
        this.authService = authService;
        this.storageService = storageService;
    }

    @Get("/session")
    public HttpResponse<Map<String, Object>> session(HttpRequest<?> request) {
        return HttpResponse.ok(Map.<String, Object>of(
            "configured", authService.isConfigured(),
            "authenticated", authService.isAuthenticated(request),
            "storageMode", storageService.getStorageMode()
        )).header(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @Post("/login")
    public HttpResponse<Map<String, Object>> login(HttpRequest<?> request, @Body AdminLoginRequest body) {
        if (!authService.isConfigured()) {
            return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of(
                    "authenticated", false,
                    "error", "Admin password is not configured (set STUDIO_ADMIN_PASSWORD)."
                ));
        }

        String password = body != null ? body.password() : null;
        if (!authService.verifyPassword(password)) {
            return HttpResponse.unauthorized()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of(
                    "authenticated", false,
                    "error", "Invalid password."
                ));
        }

        return HttpResponse.ok(Map.<String, Object>of("authenticated", true))
            .cookie(authService.createSessionCookie(request))
            .header(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @Post("/logout")
    public HttpResponse<Map<String, Object>> logout(HttpRequest<?> request) {
        return HttpResponse.ok(Map.<String, Object>of("authenticated", false))
            .cookie(authService.clearSessionCookie(request))
            .header(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @Get("/scenes")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<?> listScenes(HttpRequest<?> request) {
        HttpResponse<?> denied = requireAdmin(request);
        if (denied != null) {
            return denied;
        }
        List<SceneMetadata> scenes = storageService.listScenes();
        return HttpResponse.ok(scenes).header(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @Delete("/scenes/{id}")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<?> deleteScene(HttpRequest<?> request, @PathVariable String id) {
        HttpResponse<?> denied = requireAdmin(request);
        if (denied != null) {
            return denied;
        }
        boolean deleted = storageService.deleteScene(id);
        return deleted ? HttpResponse.noContent() : HttpResponse.notFound();
    }

    private HttpResponse<?> requireAdmin(HttpRequest<?> request) {
        if (!authService.isConfigured()) {
            return HttpResponse.status(HttpStatus.FORBIDDEN)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("error", "Admin password is not configured."));
        }
        if (!authService.isAuthenticated(request)) {
            return HttpResponse.unauthorized()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(Map.of("error", "Admin authentication required."));
        }
        return null;
    }
}
