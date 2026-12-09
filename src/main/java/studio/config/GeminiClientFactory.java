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

package studio.config;

import io.github.glaforge.gemini.interactions.GeminiInteractionsClient;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.annotation.Value;
import jakarta.inject.Singleton;

/**
 * Micronaut factory exposing the Gemini Interactions API Java SDK client
 * whenever {@code GEMINI_API_KEY} is configured.
 */
@Factory
public class GeminiClientFactory {

    @Singleton
    @Requires(property = "gemini.api-key", notEquals = "")
    public GeminiInteractionsClient geminiInteractionsClient(
        @Value("${gemini.api-key}") String apiKey
    ) {
        return GeminiInteractionsClient.builder()
            .apiKey(apiKey)
            .build();
    }
}
