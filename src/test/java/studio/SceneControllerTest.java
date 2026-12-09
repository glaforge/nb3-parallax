package studio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.core.type.Argument;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import studio.model.GenerateRequest;
import studio.model.LayerInfo;
import studio.model.SceneMetadata;
import studio.service.SceneStorageService;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SceneControllerTest implements TestPropertyProvider {

    private final Path tempStorageDir;

    SceneControllerTest() throws IOException {
        this.tempStorageDir = Files.createTempDirectory("banana-parallax-test-");
    }

    @Override
    public Map<String, String> getProperties() {
        return Map.of(
            "studio.storage-dir", tempStorageDir.toString(),
            "micronaut.server.port", "-1"
        );
    }

    @Inject
    @Client("/")
    HttpClient client;

    @Inject
    SceneStorageService storageService;

    @Test
    void healthEndpointReturnsUp() {
        Map<String, Object> body = client.toBlocking().retrieve(
            HttpRequest.GET("/api/health"),
            Argument.mapOf(String.class, Object.class)
        );
        assertEquals("UP", body.get("status"));
    }

    @Test
    void savesListsServesAndDeletesSceneSafely() {
        byte[] dummyPng = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        SceneMetadata meta = new SceneMetadata(
            "test-tokyo",
            "Tokyo Neon",
            "Midnight Ramen Trio",
            "Three bananas slurping ramen in Shinjuku.",
            "Tokyo ramen shop at night",
            "2026-12-09T00:00:00Z",
            List.of(
                new LayerInfo(0, "Sky", 0.12, -120, "layer_0.png"),
                new LayerInfo(1, "Alley", 0.36, -40, "layer_1.png"),
                new LayerInfo(2, "Three Bananas", 0.72, 40, "layer_2.png"),
                new LayerInfo(3, "Lanterns", 1.15, 120, "layer_3.png")
            ),
            null
        );

        storageService.saveScene("test-tokyo", meta, dummyPng, List.of(dummyPng, dummyPng, dummyPng, dummyPng));

        List<SceneMetadata> scenes = client.toBlocking().retrieve(
            HttpRequest.GET("/api/scenes"),
            Argument.listOf(SceneMetadata.class)
        );
        assertTrue(scenes.stream().anyMatch(s -> "test-tokyo".equals(s.id())));

        HttpResponse<byte[]> fileResp = client.toBlocking().exchange(
            HttpRequest.GET("/api/scenes/test-tokyo/files/layer_2.png"),
            byte[].class
        );
        assertEquals(HttpStatus.OK, fileResp.getStatus());
        assertEquals(MediaType.IMAGE_PNG_TYPE, fileResp.getContentType().orElse(null));
        assertArrayEquals(dummyPng, fileResp.body());

        // Reject non-image filename access (e.g. metadata.json)
        HttpClientResponseException notAllowed = assertThrows(
            HttpClientResponseException.class,
            () -> client.toBlocking().exchange(HttpRequest.GET("/api/scenes/test-tokyo/files/metadata.json"))
        );
        assertEquals(HttpStatus.NOT_FOUND, notAllowed.getStatus());

        // Delete scene
        HttpResponse<?> deleteResp = client.toBlocking().exchange(
            HttpRequest.DELETE("/api/scenes/test-tokyo")
        );
        assertEquals(HttpStatus.NO_CONTENT, deleteResp.getStatus());
    }

    @Test
    void rejectsBlankGeneratePrompt() {
        HttpClientResponseException ex = assertThrows(
            HttpClientResponseException.class,
            () -> client.toBlocking().exchange(
                HttpRequest.POST("/api/scenes/generate", new GenerateRequest("   "))
            )
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
    }
}
