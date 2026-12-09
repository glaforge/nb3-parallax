package studio.service;

import io.micronaut.json.JsonMapper;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.config.StudioConfig;
import studio.model.SceneMetadata;

/**
 * Local filesystem persistence for generated 4-layer banana parallax scenes.
 * Stores each scene under {@code <storageDir>/<sceneId>/} with {@code metadata.json},
 * {@code scene.png}, and {@code layer_0.png..layer_N.png}.
 */
@Singleton
public class SceneStorageService {

    private static final Logger LOG = LoggerFactory.getLogger(SceneStorageService.class);

    private static final Pattern SAFE_ID = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}$");
    private static final Pattern SAFE_FILE = Pattern.compile("^(scene|layer_[0-9])\\.png$");

    private final Path storageRoot;
    private final JsonMapper jsonMapper;

    public SceneStorageService(StudioConfig config, JsonMapper jsonMapper) {
        this.storageRoot = Path.of(config.getStorageDir()).toAbsolutePath().normalize();
        this.jsonMapper = jsonMapper;
        try {
            Files.createDirectories(this.storageRoot);
            LOG.info("Scene storage initialized at {}", this.storageRoot);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to initialize scene storage directory: " + this.storageRoot, e);
        }
    }

    public Path getStorageRoot() {
        return storageRoot;
    }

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

        scenes.sort(Comparator.comparing(
            (SceneMetadata s) -> s.createdAt() != null ? s.createdAt() : "",
            Comparator.reverseOrder()
        ));
        return scenes;
    }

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

    public Optional<byte[]> readImage(String id, String fileName) {
        if (fileName == null || !SAFE_FILE.matcher(fileName).matches()) {
            return Optional.empty();
        }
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
        if (id == null || !SAFE_ID.matcher(id).matches()) {
            return null;
        }
        Path candidate = storageRoot.resolve(id).normalize();
        if (!candidate.startsWith(storageRoot) || candidate.equals(storageRoot)) {
            return null;
        }
        return candidate;
    }
}
