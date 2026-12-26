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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.glaforge.gemini.interactions.GeminiInteractionsException;
import io.micronaut.json.JsonMapper;
import org.junit.jupiter.api.Test;

class SceneGenerationServiceTest {

    private final JsonMapper jsonMapper = JsonMapper.createDefault();

    @Test
    void formatsProhibitedContentErrorWithGuidance() {
        String body = "{\"error\":{\"message\":\"Request blocked due to prohibited content guidelines. "
            + "Please modify your input and retry.\",\"code\":\"prohibited_content\"}}";
        GeminiInteractionsException ex = new GeminiInteractionsException("API Request failed", 400, body);

        String formatted = SceneGenerationService.formatFailureMessage(ex, jsonMapper);
        assertTrue(formatted.contains("prohibited_content"), formatted);
        assertTrue(formatted.contains("copyrighted"), formatted);
        assertTrue(formatted.contains("original"), formatted);
    }

    @Test
    void formatsRateLimitError() {
        String body = "{\"error\":{\"message\":\"Quota exceeded\",\"code\":\"resource_exhausted\"}}";
        GeminiInteractionsException ex = new GeminiInteractionsException("API Request failed", 429, body);

        String formatted = SceneGenerationService.formatFailureMessage(ex, jsonMapper);
        assertTrue(formatted.contains("rate limit"), formatted);
        assertTrue(formatted.contains("429"), formatted);
    }

    @Test
    void formatsGenericJsonErrorMessageAndCode() {
        String body = "{\"error\":{\"message\":\"Invalid aspect ratio\",\"code\":\"invalid_argument\"}}";
        GeminiInteractionsException ex = new GeminiInteractionsException("API Request failed", 400, body);

        String formatted = SceneGenerationService.formatFailureMessage(ex, jsonMapper);
        assertEquals("Invalid aspect ratio (invalid_argument)", formatted);
    }

    @Test
    void fallsBackToHttpStatusForNonJsonBody() {
        GeminiInteractionsException ex = new GeminiInteractionsException("API Request failed", 503, "Service Unavailable");

        String formatted = SceneGenerationService.formatFailureMessage(ex, jsonMapper);
        assertTrue(formatted.contains("HTTP 503"), formatted);
    }

    @Test
    void unwrapsNestedGeminiInteractionsException() {
        String body = "{\"error\":{\"message\":\"Blocked\",\"code\":\"prohibited_content\"}}";
        RuntimeException wrapper = new RuntimeException(
            "Pipeline wrapper",
            new GeminiInteractionsException("API Request failed", 400, body)
        );

        String formatted = SceneGenerationService.formatFailureMessage(wrapper, jsonMapper);
        assertTrue(formatted.contains("prohibited_content"), formatted);
    }

    @Test
    void preservesMessageForNonGeminiException() {
        IllegalStateException ex = new IllegalStateException("GEMINI_API_KEY is not configured.");
        assertEquals(
            "GEMINI_API_KEY is not configured.",
            SceneGenerationService.formatFailureMessage(ex, jsonMapper)
        );
    }

    @Test
    void sanitizesControlCharsWhitespaceAndTruncatesForLogs() {
        assertEquals("", SceneGenerationService.sanitizeForLog(null, 50));
        assertEquals("line one line two", SceneGenerationService.sanitizeForLog("line one\r\n\t  line two\n", 50));

        String truncated = SceneGenerationService.sanitizeForLog("abcdefghij", 5);
        assertEquals("abcde...", truncated);
        assertFalse(truncated.contains("\n"));
    }
}
