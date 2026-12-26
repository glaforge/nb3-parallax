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

package studio.service;

import io.github.glaforge.gemini.interactions.GeminiInteractionsClient;
import io.github.glaforge.gemini.interactions.GeminiInteractionsException;
import io.github.glaforge.gemini.interactions.model.Config;
import io.github.glaforge.gemini.interactions.model.Content;
import io.github.glaforge.gemini.interactions.model.Interaction;
import io.github.glaforge.gemini.interactions.model.InteractionParams;
import io.github.glaforge.gemini.interactions.model.ModelOption;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.model.CraftedScenePlan;
import studio.model.GuardrailVerdict;
import studio.model.JobStatus;
import studio.model.LayerInfo;
import studio.model.SceneMetadata;

/**
 * Orchestrates the asynchronous 4-stage scene pipeline on Java 25 virtual threads:
 * 1. Gemini Decision 2 safety & prompt-injection guardrail
 * 2. Gemini 4 Hydrogen structured three-bananas parallax prompt crafting
 * 3. Nano Banana 3 widescreen 16:9 1K master scene painting
 * 4. Nano Banana 3 4-layer registered RGBA parallax decomposition & local persistence
 */
@Singleton
public class SceneGenerationService {

    private static final Logger LOG = LoggerFactory.getLogger(SceneGenerationService.class);

    private static final double[] DEFAULT_DEPTHS = {0.12, 0.36, 0.72, 1.15};
    private static final int[] DEFAULT_Z_SEPS = {-120, -40, 40, 120};

    private final Optional<GeminiInteractionsClient> clientOptional;
    private final SafetyGuardrailService guardrailService;
    private final PromptCrafterService promptCrafterService;
    private final SceneStorageService storageService;
    private final JsonMapper jsonMapper;

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, JobStatus> jobs = new ConcurrentHashMap<>();

    public SceneGenerationService(
        Optional<GeminiInteractionsClient> clientOptional,
        SafetyGuardrailService guardrailService,
        PromptCrafterService promptCrafterService,
        SceneStorageService storageService,
        JsonMapper jsonMapper
    ) {
        this.clientOptional = clientOptional;
        this.guardrailService = guardrailService;
        this.promptCrafterService = promptCrafterService;
        this.storageService = storageService;
        this.jsonMapper = jsonMapper;
    }

    public JobStatus startGeneration(String rawPrompt) {
        String prompt = rawPrompt == null ? "" : rawPrompt.trim();
        String jobId = UUID.randomUUID().toString().substring(0, 8);
        JobStatus initial = new JobStatus(
            jobId,
            JobStatus.State.QUEUED,
            "Queued for Gemini Decision 2 safety check...",
            null,
            null,
            null
        );
        jobs.put(jobId, initial);
        executor.submit(() -> runPipeline(jobId, prompt));
        return initial;
    }

    public Optional<JobStatus> getJob(String jobId) {
        return Optional.ofNullable(jobs.get(jobId));
    }

    private void runPipeline(String jobId, String prompt) {
        GuardrailVerdict verdict = null;
        JobStatus.State currentStage = JobStatus.State.CHECKING_SAFETY;
        CraftedScenePlan plan = null;
        LOG.info("Starting scene generation job {} for prompt: {}", jobId, sanitizeForLog(prompt, 300));
        try {
            // Stage 1: Gemini Decision 2 Guardrail
            currentStage = JobStatus.State.CHECKING_SAFETY;
            update(jobId, JobStatus.State.CHECKING_SAFETY,
                "Running Gemini Decision 2 guardrail (NSFW & prompt-injection check)...",
                null, null, null);

            verdict = guardrailService.check(prompt);
            if (!verdict.allowed()) {
                update(jobId, JobStatus.State.BLOCKED,
                    verdict.reason() != null ? verdict.reason() : "Blocked by Gemini Decision 2.",
                    verdict, null, null);
                return;
            }

            // Stage 2: Craft three-bananas 4-layer parallax prompt
            currentStage = JobStatus.State.CRAFTING_PROMPT;
            update(jobId, JobStatus.State.CRAFTING_PROMPT,
                "Safety passed! Crafting a 4-layer three-bananas parallax composition...",
                verdict, null, null);

            plan = promptCrafterService.craft(prompt);

            // Stage 3: Paint 16:9 1K master hero scene with Nano Banana 3
            currentStage = JobStatus.State.GENERATING_SCENE;
            update(jobId, JobStatus.State.GENERATING_SCENE,
                "Nano Banana 3 is painting \"" + plan.title() + "\" (16:9 widescreen)...",
                verdict, null, null);

            GeminiInteractionsClient client = clientOptional.orElseThrow(() ->
                new IllegalStateException("GEMINI_API_KEY is not configured.")
            );

            Interaction masterInteraction = client.create(
                InteractionParams.ModelInteractionParams.builder()
                    .model(ModelOption.GEMINI_NANO_BANANA_3)
                    .input(plan.scenePrompt())
                    .generationConfig(
                        Config.GenerationConfig.builder()
                            .thinkingLevel(Config.ThinkingLevel.HIGH)
                            .build()
                    )
                    .responseFormat(
                        Config.ImageResponseFormat.builder()
                            .mimeType(Content.ImageContent.IMAGE_PNG)
                            .aspectRatio(Config.AspectRatio.RATIO_16_9)
                            .imageSize(Config.ImageSize.SIZE_1K)
                            .build()
                    )
                    .build()
            );

            Content.ImageContent masterImg = masterInteraction.outputImage();
            if (masterImg == null || masterImg.data() == null || masterImg.data().length == 0) {
                throw new IllegalStateException("Nano Banana 3 did not return a master scene image.");
            }
            byte[] masterPng = masterImg.data();

            // Stage 4: Decompose into 4 registered parallax PNG layers
            // Omit `background` so Layer 0 remains opaque while Layers 1-3 get transparent RGBA alpha.
            currentStage = JobStatus.State.DECOMPOSING_LAYERS;
            update(jobId, JobStatus.State.DECOMPOSING_LAYERS,
                "Nano Banana 3 is decomposing \"" + plan.title() + "\" into 4 parallax layers...",
                verdict, null, null);

            Interaction decomposeInteraction = client.create(
                InteractionParams.ModelInteractionParams.builder()
                    .model(ModelOption.GEMINI_NANO_BANANA_3)
                    .input(
                        new Content.ImageContent(masterPng, Content.ImageContent.IMAGE_PNG),
                        new Content.TextContent(plan.decomposePrompt())
                    )
                    .generationConfig(
                        Config.GenerationConfig.builder()
                            .thinkingLevel(Config.ThinkingLevel.HIGH)
                            .build()
                    )
                    .responseFormat(
                        Config.ImageResponseFormat.builder()
                            .mimeType(Content.ImageContent.IMAGE_PNG)
                            .aspectRatio(Config.AspectRatio.RATIO_16_9)
                            .imageSize(Config.ImageSize.SIZE_1K)
                            .build()
                    )
                    .build()
            );

            List<Content.ImageContent> outputImages = decomposeInteraction.outputImages();
            if (outputImages == null || outputImages.size() < 2) {
                throw new IllegalStateException(
                    "Nano Banana 3 returned fewer than 2 parallax layers ("
                        + (outputImages == null ? 0 : outputImages.size()) + ")."
                );
            }

            List<byte[]> layerPngs = new ArrayList<>();
            List<LayerInfo> layerInfos = new ArrayList<>();
            int count = Math.min(outputImages.size(), 6);
            for (int i = 0; i < count; i++) {
                byte[] bytes = outputImages.get(i).data();
                if (bytes == null || bytes.length == 0) {
                    continue;
                }
                int idx = layerPngs.size();
                layerPngs.add(bytes);
                String layerName = idx < plan.layerNames().size()
                    ? plan.layerNames().get(idx)
                    : "Layer " + idx;
                double depth = depthFor(idx, count);
                int zSep = zSepFor(idx, count);
                layerInfos.add(new LayerInfo(idx, layerName, depth, zSep, "layer_" + idx + ".png"));
            }

            if (layerPngs.size() < 2) {
                throw new IllegalStateException("Decomposed layer images were empty.");
            }

            String sceneId = buildSceneId(plan.label(), jobId);
            SceneMetadata metadata = new SceneMetadata(
                sceneId,
                plan.label(),
                plan.title(),
                plan.subtitle(),
                prompt,
                Instant.now().toString(),
                layerInfos,
                verdict
            );

            storageService.saveScene(sceneId, metadata, masterPng, layerPngs);

            update(jobId, JobStatus.State.COMPLETED,
                "Ready! \"" + plan.title() + "\" (" + layerInfos.size() + " layers) saved to "
                    + (storageService.isCloudStorage() ? "Cloud Storage." : "local storage."),
                verdict, metadata, null);

        } catch (Exception e) {
            String msg = formatFailureMessage(e, jsonMapper);
            GeminiInteractionsException gex = findGeminiException(e);
            StringBuilder context = new StringBuilder();
            context.append("Scene generation job ").append(jobId)
                .append(" failed at stage ").append(currentStage)
                .append(" | prompt=").append(sanitizeForLog(prompt, 300));
            if (plan != null) {
                context.append(" | planTitle=").append(sanitizeForLog(plan.title(), 120))
                    .append(" | scenePrompt=").append(sanitizeForLog(plan.scenePrompt(), 800));
            }
            if (gex != null) {
                context.append(" | statusCode=").append(gex.getStatusCode())
                    .append(" | body=").append(sanitizeForLog(gex.getBody(), 500));
            }
            LOG.error("{}", context, e);
            update(jobId, JobStatus.State.FAILED, "Generation failed: " + msg, verdict, null, msg);
        }
    }

    public static String sanitizeForLog(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r' || c == '\n' || Character.isISOControl(c)) {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().replaceAll("\\s+", " ").trim();
        if (maxLen > 0 && cleaned.length() > maxLen) {
            return cleaned.substring(0, maxLen) + "...";
        }
        return cleaned;
    }

    public static String formatFailureMessage(Throwable throwable, JsonMapper jsonMapper) {
        GeminiInteractionsException gex = findGeminiException(throwable);
        if (gex != null) {
            int statusCode = gex.getStatusCode();
            String body = gex.getBody();
            String errorCode = null;
            String errorMessage = null;

            if (body != null && !body.isBlank() && jsonMapper != null) {
                try {
                    Map<String, Object> parsed = jsonMapper.readValue(
                        body,
                        Argument.mapOf(String.class, Object.class)
                    );
                    Object errorObj = parsed.get("error");
                    if (errorObj instanceof Map<?, ?> errorMap) {
                        Object codeVal = errorMap.get("code");
                        if (codeVal instanceof String s && !s.isBlank()) {
                            errorCode = s;
                        }
                        Object msgVal = errorMap.get("message");
                        if (msgVal instanceof String s && !s.isBlank()) {
                            errorMessage = s;
                        }
                    }
                } catch (IOException ignored) {
                    // Fall back to generic HTTP status handling when body is not JSON.
                }
            }

            if ("prohibited_content".equalsIgnoreCase(errorCode)) {
                return "Blocked by Nano Banana 3 content guidelines (prohibited_content). "
                    + "This can happen if a prompt or generated artwork resembles copyrighted characters, "
                    + "trademarks, or restricted content. Try describing an original setting or generic style and retry.";
            }
            if (statusCode == 429
                || "resource_exhausted".equalsIgnoreCase(errorCode)
                || "rate_limit_exceeded".equalsIgnoreCase(errorCode)) {
                return "Gemini API rate limit reached (HTTP 429). Please wait a moment and try again.";
            }
            if (errorMessage != null && !errorMessage.isBlank()) {
                if (errorCode != null && !errorCode.isBlank()) {
                    return errorMessage + " (" + errorCode + ")";
                }
                return statusCode > 0 ? errorMessage + " (HTTP " + statusCode + ")" : errorMessage;
            }
            if (statusCode > 0) {
                return "Gemini API request failed (HTTP " + statusCode + ").";
            }
            return gex.getMessage() != null && !gex.getMessage().isBlank()
                ? gex.getMessage()
                : "Gemini API request failed.";
        }
        return throwable != null && throwable.getMessage() != null && !throwable.getMessage().isBlank()
            ? throwable.getMessage()
            : "Unexpected error during scene generation.";
    }

    static GeminiInteractionsException findGeminiException(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof GeminiInteractionsException gex) {
                return gex;
            }
            Throwable next = current.getCause();
            if (next == current) {
                break;
            }
            current = next;
        }
        return null;
    }

    private void update(
        String jobId,
        JobStatus.State state,
        String message,
        GuardrailVerdict verdict,
        SceneMetadata scene,
        String error
    ) {
        jobs.put(jobId, new JobStatus(jobId, state, message, verdict, scene, error));
    }

    private static double depthFor(int idx, int total) {
        if (total == 4 && idx < DEFAULT_DEPTHS.length) {
            return DEFAULT_DEPTHS[idx];
        }
        double t = total <= 1 ? 0.5 : (double) idx / (total - 1);
        return Math.round((0.12 + t * 1.03) * 100.0) / 100.0;
    }

    private static int zSepFor(int idx, int total) {
        if (total == 4 && idx < DEFAULT_Z_SEPS.length) {
            return DEFAULT_Z_SEPS[idx];
        }
        double t = total <= 1 ? 0.5 : (double) idx / (total - 1);
        return (int) Math.round(-120 + t * 240);
    }

    private static String buildSceneId(String label, String jobId) {
        String slug = label.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("^-+|-+$", "");
        if (slug.isBlank()) {
            slug = "banana-scene";
        }
        if (slug.length() > 36) {
            slug = slug.substring(0, 36).replaceAll("-+$", "");
        }
        return slug + "-" + jobId.substring(0, 4);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
