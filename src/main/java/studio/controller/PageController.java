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
import io.micronaut.http.HttpResponse;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * Serves HTML entrypoints for dedicated scene URLs ({@code /scenes/{id}})
 * and the hidden password-protected {@code /admin} page.
 */
@Controller
public class PageController {

    private final String indexHtml;
    private final String adminHtml;

    public PageController() {
        this.indexHtml = readClasspathResource("public/index.html");
        this.adminHtml = readClasspathResource("templates/admin.html");
    }

    @Get(value = "/scenes/{id}", produces = MediaType.TEXT_HTML)
    public HttpResponse<String> scenePage(@PathVariable String id) {
        return HttpResponse.ok(indexHtml)
            .contentType(MediaType.TEXT_HTML_TYPE)
            .header(HttpHeaders.CACHE_CONTROL, "no-cache");
    }

    @Get(value = "/admin", produces = MediaType.TEXT_HTML)
    public HttpResponse<String> adminPage() {
        return HttpResponse.ok(adminHtml)
            .contentType(MediaType.TEXT_HTML_TYPE)
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .header("X-Robots-Tag", "noindex, nofollow");
    }

    private static String readClasspathResource(String path) {
        try (InputStream in = PageController.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing classpath resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read classpath resource: " + path, e);
        }
    }
}
