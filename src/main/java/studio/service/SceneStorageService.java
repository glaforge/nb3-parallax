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

import com.google.api.gax.paging.Page;
import com.google.cloud.storage.Blob;
import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageOptions;
import io.micronaut.json.JsonMapper;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.config.StudioConfig;
import studio.model.SceneMetadata;

/**
 * Persistence for generated 4-layer banana parallax scenes.
 * Uses Google Cloud Storage when {@code studio.gcs-bucket} ({@code STUDIO_GCS_BUCKET}) is set,
 * otherwise falls back to the local filesystem under {@code studio.storage-dir}.
 * Each scene stores {@code metadata.json}, {@code scene.png}, and {@code layer_0.png..layer_N.png}.
 */
@Singleton
public class SceneStorageService {

    private static final Logger LOG = LoggerFactory.getLogger(SceneStorageService.class);

    private static final Pattern SAFE_ID = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}$");
    private static final Pattern SAFE_FILE = Pattern.compile("^(scene|layer_[0-9])\\.png$");
    private static final String IMMUTABLE_CACHE_CONTROL = "public, max-age=31536000, immutable";

    private final StorageBackend backend;
    private final Path storageRoot;
    private final String gcsBucket;

    @Inject
    public SceneStorageService(StudioConfig config, JsonMapper jsonMapper) {
        String bucket = config.getGcsBucket() != null ? config.getGcsBucket().trim() : "";
        if (!bucket.isEmpty()) {
            this.gcsBucket = bucket;
            this.storageRoot = null;
            String prefix = normalizePrefix(config.getGcsPrefix());
            Storage storage = StorageOptions.getDefaultInstance().getService();
            this.backend = new GcsStorageBackend(storage, bucket, prefix, jsonMapper);
            LOG.info("Scene storage initialized using Google Cloud Storage: gs://{}/{}", bucket, prefix);
        } else {
            this.gcsBucket = "";
            this.storageRoot = Path.of(config.getStorageDir()).toAbsolutePath().normalize();
            this.backend = new LocalStorageBackend(this.storageRoot, jsonMapper);
            LOG.info("Scene storage initialized on local filesystem at {}", this.storageRoot);
        }
    }

    SceneStorageService(Storage storage, String bucket, String prefix, JsonMapper jsonMapper) {
        this.gcsBucket = bucket;
        this.storageRoot = null;
        this.backend = new GcsStorageBackend(storage, bucket, normalizePrefix(prefix), jsonMapper);
    }

    public boolean isCloudStorage() {
        return !gcsBucket.isEmpty();
    }

    public String getStorageMode() {
        return isCloudStorage() ? "gcs" : "local";
    }

    public String getGcsBucket() {
        return gcsBucket;
    }

    public Path getStorageRoot() {
        return storageRoot;
    }

    public List<SceneMetadata> listScenes() {
        return backend.listScenes();
    }

    public Optional<SceneMetadata> getScene(String id) {
        if (!isSafeId(id)) {
            return Optional.empty();
        }
        return backend.getScene(id);
    }

    public Optional<byte[]> readImage(String id, String fileName) {
        if (!isSafeId(id) || fileName == null || !SAFE_FILE.matcher(fileName).matches()) {
            return Optional.empty();
        }
        return backend.readImage(id, fileName);
    }

    public Optional<byte[]> readGif(String id) {
        if (!isSafeId(id)) {
            return Optional.empty();
        }
        return backend.readGif(id);
    }

    public void saveGif(String id, byte[] gifBytes) {
        if (!isSafeId(id)) {
            throw new IllegalArgumentException("Invalid scene id: " + id);
        }
        backend.saveGif(id, gifBytes);
    }

    public SceneMetadata saveScene(
        String id,
        SceneMetadata metadata,
        byte[] masterPng,
        List<byte[]> layerPngs
    ) {
        if (!isSafeId(id)) {
            throw new IllegalArgumentException("Invalid scene id: " + id);
        }
        return backend.saveScene(id, metadata, masterPng, layerPngs);
    }

    public boolean deleteScene(String id) {
        if (!isSafeId(id)) {
            return false;
        }
        return backend.deleteScene(id);
    }

    private static boolean isSafeId(String id) {
        return id != null && SAFE_ID.matcher(id).matches();
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null) {
            return "";
        }
        String trimmed = prefix.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static void sortByCreatedAtDesc(List<SceneMetadata> scenes) {
        scenes.sort(Comparator.comparing(
            (SceneMetadata s) -> s.createdAt() != null ? s.createdAt() : "",
            Comparator.reverseOrder()
        ));
    }

    private interface StorageBackend {
        List<SceneMetadata> listScenes();
        Optional<SceneMetadata> getScene(String id);
        Optional<byte[]> readImage(String id, String fileName);
        Optional<byte[]> readGif(String id);
        void saveGif(String id, byte[] gifBytes);
        SceneMetadata saveScene(String id, SceneMetadata metadata, byte[] masterPng, List<byte[]> layerPngs);
        boolean deleteScene(String id);
    }

    private static final class LocalStorageBackend implements StorageBackend {
        private final Path storageRoot;
        private final JsonMapper jsonMapper;

        LocalStorageBackend(Path storageRoot, JsonMapper jsonMapper) {
            this.storageRoot = storageRoot;
            this.jsonMapper = jsonMapper;
            try {
                Files.createDirectories(this.storageRoot);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to initialize scene storage directory: " + this.storageRoot, e);
            }
        }

        @Override
        public List<SceneMetadata> listScenes() {
            if (!Files.isDirectory(storageRoot)) {
                return List.of();
            }
            List<SceneMetadata> scenes = new ArrayList<>();
            try (Stream<Path> dirs = Files.list(storageRoot)) {
                dirs.filter(Files::isDirectory).forEach(dir -> {
                    Path metaFile = dir.resolve("metadata.json");
                    if (Files.isRegularFile(metaFile)) {
                        try {
                            scenes.add(jsonMapper.readValue(Files.readAllBytes(metaFile), SceneMetadata.class));
                        } catch (IOException e) {
                            LOG.warn("Skipping unreadable metadata file {}", metaFile, e);
                        }
                    }
                });
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to list scenes in " + storageRoot, e);
            }

            sortByCreatedAtDesc(scenes);
            return scenes;
        }

        @Override
        public Optional<SceneMetadata> getScene(String id) {
            Path sceneDir = resolveSafeSceneDir(id);
            if (sceneDir == null) {
                return Optional.empty();
            }
            Path metaFile = sceneDir.resolve("metadata.json");
            if (!Files.isRegularFile(metaFile)) {
                return Optional.empty();
            }
            try {
                return Optional.of(jsonMapper.readValue(Files.readAllBytes(metaFile), SceneMetadata.class));
            } catch (IOException e) {
                LOG.warn("Failed to read metadata for scene {}", id, e);
                return Optional.empty();
            }
        }

        @Override
        public Optional<byte[]> readImage(String id, String fileName) {
            Path sceneDir = resolveSafeSceneDir(id);
            if (sceneDir == null) {
                return Optional.empty();
            }
            Path file = sceneDir.resolve(fileName).normalize();
            if (!file.startsWith(sceneDir) || !Files.isRegularFile(file)) {
                return Optional.empty();
            }
            try {
                return Optional.of(Files.readAllBytes(file));
            } catch (IOException e) {
                LOG.warn("Failed to read image {}/{}", id, fileName, e);
                return Optional.empty();
            }
        }

        @Override
        public Optional<byte[]> readGif(String id) {
            return readImage(id, "parallax.gif");
        }

        @Override
        public void saveGif(String id, byte[] gifBytes) {
            Path sceneDir = resolveSafeSceneDir(id);
            if (sceneDir == null) {
                throw new IllegalArgumentException("Invalid scene id: " + id);
            }
            try {
                Files.createDirectories(sceneDir);
                Files.write(sceneDir.resolve("parallax.gif"), gifBytes);
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to persist parallax.gif for scene " + id, e);
            }
        }

        @Override
        public SceneMetadata saveScene(
            String id,
            SceneMetadata metadata,
            byte[] masterPng,
            List<byte[]> layerPngs
        ) {
            Path sceneDir = resolveSafeSceneDir(id);
            if (sceneDir == null) {
                throw new IllegalArgumentException("Invalid scene id: " + id);
            }
            try {
                Files.createDirectories(sceneDir);
                Files.write(sceneDir.resolve("scene.png"), masterPng);
                for (int i = 0; i < layerPngs.size(); i++) {
                    Files.write(sceneDir.resolve("layer_" + i + ".png"), layerPngs.get(i));
                }
                byte[] metaBytes = jsonMapper.writeValueAsBytes(metadata);
                Files.write(sceneDir.resolve("metadata.json"), metaBytes);
                LOG.info("Saved scene '{}' with {} layers at {}", id, layerPngs.size(), sceneDir);
                return metadata;
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to persist scene " + id, e);
            }
        }

        @Override
        public boolean deleteScene(String id) {
            Path sceneDir = resolveSafeSceneDir(id);
            if (sceneDir == null || !Files.isDirectory(sceneDir)) {
                return false;
            }
            try (Stream<Path> walk = Files.walk(sceneDir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
                LOG.info("Deleted scene '{}'", id);
                return true;
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to delete scene " + id, e);
            }
        }

        private Path resolveSafeSceneDir(String id) {
            Path candidate = storageRoot.resolve(id).normalize();
            if (!candidate.startsWith(storageRoot) || candidate.equals(storageRoot)) {
                return null;
            }
            return candidate;
        }
    }

    private static final class GcsStorageBackend implements StorageBackend {
        private final Storage storage;
        private final String bucket;
        private final String basePrefix;
        private final JsonMapper jsonMapper;

        GcsStorageBackend(Storage storage, String bucket, String prefix, JsonMapper jsonMapper) {
            this.storage = storage;
            this.bucket = bucket;
            this.basePrefix = prefix.isEmpty() ? "" : prefix + "/";
            this.jsonMapper = jsonMapper;
        }

        @Override
        public List<SceneMetadata> listScenes() {
            List<Blob> metadataBlobs = new ArrayList<>();
            Page<Blob> page = basePrefix.isEmpty()
                ? storage.list(bucket)
                : storage.list(bucket, Storage.BlobListOption.prefix(basePrefix));

            for (Blob blob : page.iterateAll()) {
                String name = blob.getName();
                if (!name.startsWith(basePrefix) || !name.endsWith("/metadata.json")) {
                    continue;
                }
                String relative = name.substring(basePrefix.length());
                String sceneId = relative.substring(0, relative.length() - "/metadata.json".length());
                if (isSafeId(sceneId)) {
                    metadataBlobs.add(blob);
                }
            }

            List<SceneMetadata> scenes = new ArrayList<>(metadataBlobs.size());
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                List<Future<Optional<SceneMetadata>>> futures = new ArrayList<>(metadataBlobs.size());
                for (Blob blob : metadataBlobs) {
                    futures.add(executor.submit(() -> readMetadataBlob(blob)));
                }
                for (Future<Optional<SceneMetadata>> future : futures) {
                    try {
                        future.get().ifPresent(scenes::add);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted while listing scenes from GCS", e);
                    } catch (ExecutionException e) {
                        LOG.warn("Skipping unreadable metadata blob from GCS", e.getCause());
                    }
                }
            }

            sortByCreatedAtDesc(scenes);
            return scenes;
        }

        @Override
        public Optional<SceneMetadata> getScene(String id) {
            Blob blob = storage.get(BlobId.of(bucket, objectName(id, "metadata.json")));
            if (blob == null || !blob.exists()) {
                return Optional.empty();
            }
            return readMetadataBlob(blob);
        }

        @Override
        public Optional<byte[]> readImage(String id, String fileName) {
            Blob blob = storage.get(BlobId.of(bucket, objectName(id, fileName)));
            if (blob == null || !blob.exists()) {
                return Optional.empty();
            }
            return Optional.of(blob.getContent());
        }

        @Override
        public Optional<byte[]> readGif(String id) {
            return readImage(id, "parallax.gif");
        }

        @Override
        public void saveGif(String id, byte[] gifBytes) {
            BlobInfo info = BlobInfo.newBuilder(BlobId.of(bucket, objectName(id, "parallax.gif")))
                .setContentType("image/gif")
                .setCacheControl(IMMUTABLE_CACHE_CONTROL)
                .build();
            storage.create(info, gifBytes);
        }

        @Override
        public SceneMetadata saveScene(
            String id,
            SceneMetadata metadata,
            byte[] masterPng,
            List<byte[]> layerPngs
        ) {
            try {
                try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                    List<Future<?>> uploads = new ArrayList<>(layerPngs.size() + 1);
                    uploads.add(executor.submit(() -> uploadPng(id, "scene.png", masterPng)));
                    for (int i = 0; i < layerPngs.size(); i++) {
                        final int idx = i;
                        final byte[] bytes = layerPngs.get(i);
                        uploads.add(executor.submit(() -> uploadPng(id, "layer_" + idx + ".png", bytes)));
                    }
                    for (Future<?> upload : uploads) {
                        upload.get();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while uploading scene assets to GCS", e);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new IllegalStateException("Failed to upload scene assets to GCS", cause);
                }

                byte[] metaBytes = jsonMapper.writeValueAsBytes(metadata);
                BlobInfo metaInfo = BlobInfo.newBuilder(BlobId.of(bucket, objectName(id, "metadata.json")))
                    .setContentType("application/json")
                    .build();
                storage.create(metaInfo, metaBytes);

                LOG.info("Saved scene '{}' with {} layers to gs://{}/{}", id, layerPngs.size(), bucket, scenePrefix(id));
                return metadata;
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to serialize metadata for scene " + id, e);
            }
        }

        @Override
        public boolean deleteScene(String id) {
            String prefix = scenePrefix(id);
            List<BlobId> blobIds = new ArrayList<>();
            Page<Blob> page = storage.list(bucket, Storage.BlobListOption.prefix(prefix));
            for (Blob blob : page.iterateAll()) {
                blobIds.add(blob.getBlobId());
            }
            if (blobIds.isEmpty()) {
                return false;
            }
            storage.delete(blobIds);
            LOG.info("Deleted scene '{}' ({} objects) from gs://{}/{}", id, blobIds.size(), bucket, prefix);
            return true;
        }

        private void uploadPng(String id, String fileName, byte[] pngBytes) {
            BlobInfo info = BlobInfo.newBuilder(BlobId.of(bucket, objectName(id, fileName)))
                .setContentType("image/png")
                .setCacheControl(IMMUTABLE_CACHE_CONTROL)
                .build();
            storage.create(info, pngBytes);
        }

        private Optional<SceneMetadata> readMetadataBlob(Blob blob) {
            try {
                return Optional.of(jsonMapper.readValue(blob.getContent(), SceneMetadata.class));
            } catch (IOException e) {
                LOG.warn("Skipping unreadable GCS metadata object gs://{}/{}", bucket, blob.getName(), e);
                return Optional.empty();
            }
        }

        private String scenePrefix(String id) {
            return basePrefix + id + "/";
        }

        private String objectName(String id, String fileName) {
            return scenePrefix(id) + fileName;
        }
    }
}
