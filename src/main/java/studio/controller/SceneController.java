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

import io.github.glaforge.gemini.interactions.GeminiInteractionsClient;
import io.github.glaforge.gemini.interactions.GeminiInteractionsException;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Delete;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.json.JsonMapper;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.model.GenerateRequest;
import studio.model.JobStatus;
import studio.model.SceneMetadata;
import studio.service.AdminAuthService;
import studio.service.ParallaxGifService;
import studio.service.SafetyGuardrailService;
import studio.service.SceneGenerationService;
import studio.service.SceneStorageService;

/**
 * REST API for Banana Parallax Studio.
 */
@Controller("/api")
public class SceneController {

    private static final Logger LOG = LoggerFactory.getLogger(SceneController.class);

    private final SceneStorageService storageService;
    private final SafetyGuardrailService guardrailService;
    private final SceneGenerationService generationService;
    private final ParallaxGifService gifService;
    private final AdminAuthService adminAuthService;
    private final JsonMapper jsonMapper;
    private final boolean apiKeyConfigured;

    public SceneController(
        SceneStorageService storageService,
        SafetyGuardrailService guardrailService,
        SceneGenerationService generationService,
        ParallaxGifService gifService,
        AdminAuthService adminAuthService,
        JsonMapper jsonMapper,
        Optional<GeminiInteractionsClient> clientOptional
    ) {
        this.storageService = storageService;
        this.guardrailService = guardrailService;
        this.generationService = generationService;
        this.gifService = gifService;
        this.adminAuthService = adminAuthService;
        this.jsonMapper = jsonMapper;
        this.apiKeyConfigured = clientOptional.isPresent();
    }

    @Get("/health")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public Map<String, Object> health() {
        return Map.of(
            "status", "UP",
            "apiKeyConfigured", apiKeyConfigured,
            "storageMode", storageService.getStorageMode(),
            "sceneCount", storageService.listScenes().size()
        );
    }

    @Get("/scenes")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public List<SceneMetadata> listScenes() {
        return storageService.listScenes();
    }

    @Get("/scenes/{id}")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<SceneMetadata> getScene(@PathVariable String id) {
        return storageService.getScene(id)
            .map(HttpResponse::ok)
            .orElseGet(HttpResponse::notFound);
    }

    @Get(value = "/scenes/{id}/files/{fileName}", produces = MediaType.IMAGE_PNG)
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<byte[]> getSceneFile(
        @PathVariable String id,
        @PathVariable String fileName
    ) {
        return storageService.readImage(id, fileName)
            .map(bytes -> HttpResponse.ok(bytes)
                .contentType(MediaType.IMAGE_PNG_TYPE)
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable"))
            .orElseGet(HttpResponse::notFound);
    }

    @Get(value = "/scenes/{id}/parallax.gif", produces = MediaType.IMAGE_GIF)
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<byte[]> getParallaxGif(@PathVariable String id) {
        return gifService.getOrGenerateGif(id)
            .map(bytes -> HttpResponse.ok(bytes)
                .contentType(MediaType.IMAGE_GIF_TYPE)
                .header(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"" + id + "-parallax.gif\""
                )
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable"))
            .orElseGet(HttpResponse::notFound);
    }

    @Post("/scenes/check")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<?> checkSafety(@Body GenerateRequest request) {
        String prompt = request != null ? request.prompt() : null;
        try {
            return HttpResponse.ok(guardrailService.check(prompt));
        } catch (GeminiInteractionsException e) {
            String msg = SceneGenerationService.formatFailureMessage(e, jsonMapper);
            LOG.warn(
                "Safety check API error | prompt={} | statusCode={} | body={}",
                SceneGenerationService.sanitizeForLog(prompt, 300),
                e.getStatusCode(),
                SceneGenerationService.sanitizeForLog(e.getBody(), 500)
            );
            if (e.getStatusCode() >= 400 && e.getStatusCode() < 500) {
                return HttpResponse.badRequest(Map.of("error", msg));
            }
            return HttpResponse.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", msg));
        }
    }

    @Post("/scenes/generate")
    public HttpResponse<?> generateScene(@Body GenerateRequest request) {
        String prompt = request != null && request.prompt() != null ? request.prompt().trim() : "";
        if (prompt.isBlank()) {
            return HttpResponse.badRequest(Map.of(
                "error", "Please enter a scene description."
            ));
        }
        if (prompt.length() > 600) {
            return HttpResponse.badRequest(Map.of(
                "error", "Scene description must be 600 characters or fewer."
            ));
        }
        JobStatus job = generationService.startGeneration(prompt);
        return HttpResponse.accepted().body(job);
    }

    @Get("/jobs/{jobId}")
    public HttpResponse<JobStatus> getJob(@PathVariable String jobId) {
        return generationService.getJob(jobId)
            .map(HttpResponse::ok)
            .orElseGet(HttpResponse::notFound);
    }

    @Delete("/scenes/{id}")
    @ExecuteOn(TaskExecutors.BLOCKING)
    public HttpResponse<?> deleteScene(HttpRequest<?> request, @PathVariable String id) {
        if (!adminAuthService.isConfigured()) {
            return HttpResponse.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Admin password is not configured."));
        }
        if (!adminAuthService.isAuthenticated(request)) {
            return HttpResponse.unauthorized()
                .body(Map.of("error", "Admin authentication required."));
        }
        boolean deleted = storageService.deleteScene(id);
        return deleted ? HttpResponse.noContent() : HttpResponse.notFound();
    }
}
