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
