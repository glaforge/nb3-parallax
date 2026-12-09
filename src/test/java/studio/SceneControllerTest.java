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

package studio;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micronaut.core.type.Argument;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.HttpRequest;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.client.HttpClient;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.http.client.exceptions.HttpClientResponseException;
import io.micronaut.http.cookie.Cookie;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import studio.model.AdminLoginRequest;
import studio.model.GenerateRequest;
import studio.model.LayerInfo;
import studio.model.SceneMetadata;
import studio.service.AdminAuthService;
import studio.service.SceneStorageService;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SceneControllerTest implements TestPropertyProvider {

    private static final String TEST_ADMIN_PASSWORD = "test-banana-secret-pw";

    private final Path tempStorageDir;

    SceneControllerTest() throws IOException {
        this.tempStorageDir = Files.createTempDirectory("banana-parallax-test-");
    }

    @Override
    public Map<String, String> getProperties() {
        return Map.of(
            "studio.storage-dir", tempStorageDir.toString(),
            "studio.admin-password", TEST_ADMIN_PASSWORD,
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
        assertEquals("local", body.get("storageMode"));
    }

    @Test
    void dedicatedSceneUrlAndHiddenAdminPageReturnHtml() {
        HttpResponse<String> scenePage = client.toBlocking().exchange(
            HttpRequest.GET("/scenes/test-scene"),
            String.class
        );
        assertEquals(HttpStatus.OK, scenePage.getStatus());
        assertTrue(scenePage.body().contains("Banana Parallax Studio"));
        assertTrue(!scenePage.body().contains("btn-delete-scene"));

        HttpResponse<String> adminPage = client.toBlocking().exchange(
            HttpRequest.GET("/admin"),
            String.class
        );
        assertEquals(HttpStatus.OK, adminPage.getStatus());
        assertTrue(adminPage.body().contains("Studio Admin"));
        assertEquals("noindex, nofollow", adminPage.header("X-Robots-Tag"));
    }

    @Test
    void savesListsServesAndProtectsDeleteWithAdminAuth() {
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

        // Reject unauthenticated delete and admin scene list
        HttpClientResponseException unauthDelete = assertThrows(
            HttpClientResponseException.class,
            () -> client.toBlocking().exchange(HttpRequest.DELETE("/api/scenes/test-tokyo"))
        );
        assertEquals(HttpStatus.UNAUTHORIZED, unauthDelete.getStatus());

        HttpClientResponseException unauthAdminList = assertThrows(
            HttpClientResponseException.class,
            () -> client.toBlocking().exchange(HttpRequest.GET("/api/admin/scenes"))
        );
        assertEquals(HttpStatus.UNAUTHORIZED, unauthAdminList.getStatus());

        // Reject wrong password
        HttpClientResponseException badLogin = assertThrows(
            HttpClientResponseException.class,
            () -> client.toBlocking().exchange(
                HttpRequest.POST("/api/admin/login", new AdminLoginRequest("wrong-password"))
            )
        );
        assertEquals(HttpStatus.UNAUTHORIZED, badLogin.getStatus());

        // Sign in with valid password and obtain session cookie
        HttpResponse<Map<String, Object>> loginResp = client.toBlocking().exchange(
            HttpRequest.POST("/api/admin/login", new AdminLoginRequest(TEST_ADMIN_PASSWORD)),
            Argument.mapOf(String.class, Object.class)
        );
        assertEquals(HttpStatus.OK, loginResp.getStatus());
        String setCookie = loginResp.header(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        assertTrue(setCookie.contains(AdminAuthService.SESSION_COOKIE_NAME + "="));
        String cookiePair = setCookie.split(";", 2)[0];
        String cookieValue = cookiePair.substring(cookiePair.indexOf('=') + 1);
        Cookie sessionCookie = Cookie.of(AdminAuthService.SESSION_COOKIE_NAME, cookieValue);

        // Authenticated admin list works
        List<SceneMetadata> adminScenes = client.toBlocking().retrieve(
            HttpRequest.GET("/api/admin/scenes").cookie(sessionCookie),
            Argument.listOf(SceneMetadata.class)
        );
        assertTrue(adminScenes.stream().anyMatch(s -> "test-tokyo".equals(s.id())));

        // Authenticated admin delete works
        HttpResponse<?> deleteResp = client.toBlocking().exchange(
            HttpRequest.DELETE("/api/admin/scenes/test-tokyo").cookie(sessionCookie)
        );
        assertEquals(HttpStatus.NO_CONTENT, deleteResp.getStatus());
    }

    @Test
    void generatesAndCachesLoopingParallaxGif() throws IOException {
        byte[] bgPng = createTestPng(64, 36, new Color(30, 120, 190), false);
        byte[] fgPng = createTestPng(64, 36, new Color(240, 200, 40), true);
        SceneMetadata meta = new SceneMetadata(
            "test-gif-scene",
            "Gif Test",
            "Animated Banana Test",
            "Testing GIF rendering.",
            "Test GIF",
            "2026-12-09T00:00:00Z",
            List.of(
                new LayerInfo(0, "Sky", 0.12, -120, "layer_0.png"),
                new LayerInfo(1, "Bananas", 0.72, 40, "layer_1.png")
            ),
            null
        );
        storageService.saveScene("test-gif-scene", meta, bgPng, List.of(bgPng, fgPng));

        HttpResponse<byte[]> gifResp = client.toBlocking().exchange(
            HttpRequest.GET("/api/scenes/test-gif-scene/parallax.gif"),
            byte[].class
        );
        assertEquals(HttpStatus.OK, gifResp.getStatus());
        assertEquals(MediaType.IMAGE_GIF_TYPE, gifResp.getContentType().orElse(null));
        byte[] gifBytes = gifResp.body();
        assertNotNull(gifBytes);
        assertTrue(gifBytes.length > 1000);
        String header = new String(gifBytes, 0, 6, StandardCharsets.US_ASCII);
        assertEquals("GIF89a", header);
        assertTrue(storageService.readGif("test-gif-scene").isPresent());
        storageService.deleteScene("test-gif-scene");
    }

    private static byte[] createTestPng(int w, int h, Color fill, boolean transparentCorners) throws IOException {
        BufferedImage img = new BufferedImage(w, h, transparentCorners ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        if (transparentCorners) {
            g.setColor(fill);
            g.fillOval(w / 4, h / 4, w / 2, h / 2);
        } else {
            g.setColor(fill);
            g.fillRect(0, 0, w, h);
        }
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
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
