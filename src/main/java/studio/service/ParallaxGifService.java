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

import jakarta.inject.Singleton;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import studio.model.LayerInfo;
import studio.model.SceneMetadata;

/**
 * Generates seamlessly looping 4-layer parallax animated GIFs in pure Java 25
 * (no external ffmpeg/ImageMagick required) using Median-Cut 256-color quantization,
 * Bayer 4x4 ordered dithering, and JDK ImageIO's native GIF sequence writer.
 * Generated GIFs are cached in {@link SceneStorageService} (GCS or local filesystem).
 */
@Singleton
public class ParallaxGifService {

    private static final Logger LOG = LoggerFactory.getLogger(ParallaxGifService.class);

    static {
        System.setProperty("java.awt.headless", "true");
    }

    static final int GIF_WIDTH = 640;
    static final int GIF_HEIGHT = 360;
    static final int TOTAL_FRAMES = 60;       // 3.6s seamless figure-8 loop at ~16.7 fps
    static final int FRAME_DELAY_CS = 6;      // 60ms per frame (in centiseconds)
    private static final int PALETTE_SIZE = 256;

    private static final int[][] BAYER_4X4 = {
        { 0,  8,  2, 10},
        {12,  4, 14,  6},
        { 3, 11,  1,  9},
        {15,  7, 13,  5}
    };

    private final SceneStorageService storageService;
    private final ConcurrentHashMap<String, Object> sceneLocks = new ConcurrentHashMap<>();

    public ParallaxGifService(SceneStorageService storageService) {
        this.storageService = storageService;
    }

    /**
     * Returns the cached {@code parallax.gif} for the scene if present,
     * otherwise renders it from the scene's layers, persists it to storage, and returns it.
     */
    public Optional<byte[]> getOrGenerateGif(String sceneId) {
        Optional<byte[]> cached = storageService.readGif(sceneId);
        if (cached.isPresent()) {
            return cached;
        }

        Optional<SceneMetadata> metaOpt = storageService.getScene(sceneId);
        if (metaOpt.isEmpty()) {
            return Optional.empty();
        }

        Object lock = sceneLocks.computeIfAbsent(sceneId, k -> new Object());
        synchronized (lock) {
            try {
                Optional<byte[]> cachedAfterLock = storageService.readGif(sceneId);
                if (cachedAfterLock.isPresent()) {
                    return cachedAfterLock;
                }

                SceneMetadata metadata = metaOpt.get();
                long startNs = System.nanoTime();
                byte[] gifBytes = renderGif(sceneId, metadata);
                storageService.saveGif(sceneId, gifBytes);
                long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                LOG.info(
                    "Generated parallax GIF for scene '{}' ({} KB in {} ms)",
                    sceneId,
                    gifBytes.length / 1024,
                    elapsedMs
                );
                return Optional.of(gifBytes);
            } finally {
                sceneLocks.remove(sceneId, lock);
            }
        }
    }

    byte[] renderGif(String sceneId, SceneMetadata metadata) {
        List<LayerInfo> layerInfos = metadata.layers();
        if (layerInfos == null || layerInfos.isEmpty()) {
            throw new IllegalStateException("Scene '" + sceneId + "' has no layers to animate.");
        }

        List<BufferedImage> layers = new ArrayList<>(layerInfos.size());
        double[] depths = new double[layerInfos.size()];
        for (int i = 0; i < layerInfos.size(); i++) {
            LayerInfo info = layerInfos.get(i);
            byte[] pngBytes = storageService.readImage(sceneId, info.fileName())
                .orElseThrow(() -> new IllegalStateException(
                    "Missing layer image '" + info.fileName() + "' for scene '" + sceneId + "'"
                ));
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(pngBytes));
                if (img == null) {
                    throw new IllegalStateException("Unreadable PNG layer: " + info.fileName());
                }
                layers.add(img);
                depths[i] = info.depth();
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to decode layer " + info.fileName(), e);
            }
        }

        return renderGifFromLayers(layers, depths);
    }

    byte[] renderGifFromLayers(List<BufferedImage> layers, double[] depths) {
        double srcW = layers.getFirst().getWidth();
        double srcH = layers.getFirst().getHeight();
        double baseScale = Math.max((double) GIF_WIDTH / srcW, (double) GIF_HEIGHT / srcH);

        double maxShiftX = GIF_WIDTH * 0.052;
        double maxShiftY = GIF_HEIGHT * 0.052;

        double[] overscans = new double[layers.size()];
        for (int i = 0; i < layers.size(); i++) {
            double sx = maxShiftX * depths[i];
            double sy = maxShiftY * depths[i];
            double minNeeded = 1.0 + 2.0 * Math.max(sx / GIF_WIDTH, sy / GIF_HEIGHT) + 0.015;
            overscans[i] = Math.max(1.0 + Math.min(0.18, depths[i] * 0.11), minNeeded);
        }

        // Step 1: Render 4 evenly spaced reference frames to build an optimal scene palette
        int[] sampleFrameIndices = {0, TOTAL_FRAMES / 4, TOTAL_FRAMES / 2, (3 * TOTAL_FRAMES) / 4};
        int[][] sampleRgbFrames = new int[sampleFrameIndices.length][];
        for (int s = 0; s < sampleFrameIndices.length; s++) {
            BufferedImage frame = renderRgbFrame(
                layers, depths, overscans, srcW, srcH, baseScale, maxShiftX, maxShiftY, sampleFrameIndices[s]
            );
            sampleRgbFrames[s] = frame.getRGB(0, 0, GIF_WIDTH, GIF_HEIGHT, null, 0, GIF_WIDTH);
        }

        int[] palette = buildMedianCutPalette(sampleRgbFrames, PALETTE_SIZE);
        IndexColorModel colorModel = createIndexColorModel(palette);
        byte[] rgb555Lut = buildRgb555Lut(palette);

        // Step 2: Render and quantize all frames in parallel on Java 25 virtual threads
        BufferedImage[] indexedFrames = new BufferedImage[TOTAL_FRAMES];
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>(TOTAL_FRAMES);
            for (int f = 0; f < TOTAL_FRAMES; f++) {
                final int frameIdx = f;
                futures.add(executor.submit(() -> {
                    BufferedImage rgbFrame = renderRgbFrame(
                        layers, depths, overscans, srcW, srcH, baseScale, maxShiftX, maxShiftY, frameIdx
                    );
                    indexedFrames[frameIdx] = quantizeWithBayerDither(rgbFrame, colorModel, rgb555Lut);
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while rendering parallax GIF frames", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException("Failed to render parallax GIF frames", cause);
        }

        // Step 3: Encode looping animated GIF with JDK ImageIO
        return encodeAnimatedGif(indexedFrames, colorModel);
    }

    private static BufferedImage renderRgbFrame(
        List<BufferedImage> layers,
        double[] depths,
        double[] overscans,
        double srcW,
        double srcH,
        double baseScale,
        double maxShiftX,
        double maxShiftY,
        int frameIdx
    ) {
        double angle = (2.0 * Math.PI * frameIdx) / TOTAL_FRAMES;
        double nx = Math.sin(angle);
        double ny = 0.65 * Math.sin(2.0 * angle);

        BufferedImage canvas = new BufferedImage(GIF_WIDTH, GIF_HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        for (int i = 0; i < layers.size(); i++) {
            double d = depths[i];
            double tx = -nx * maxShiftX * d;
            double ty = -ny * maxShiftY * d;
            double scale = baseScale * overscans[i];

            AffineTransform at = new AffineTransform();
            at.translate(GIF_WIDTH / 2.0 + tx, GIF_HEIGHT / 2.0 + ty);
            at.scale(scale, scale);
            at.translate(-srcW / 2.0, -srcH / 2.0);
            g.drawImage(layers.get(i), at, null);
        }
        g.dispose();
        return canvas;
    }

    private static BufferedImage quantizeWithBayerDither(
        BufferedImage rgbFrame,
        IndexColorModel colorModel,
        byte[] rgb555Lut
    ) {
        int[] srcPixels = rgbFrame.getRGB(0, 0, GIF_WIDTH, GIF_HEIGHT, null, 0, GIF_WIDTH);
        BufferedImage indexed = new BufferedImage(GIF_WIDTH, GIF_HEIGHT, BufferedImage.TYPE_BYTE_INDEXED, colorModel);
        byte[] dstPixels = ((DataBufferByte) indexed.getRaster().getDataBuffer()).getData();

        for (int y = 0; y < GIF_HEIGHT; y++) {
            int rowOffset = y * GIF_WIDTH;
            int[] bayerRow = BAYER_4X4[y & 3];
            for (int x = 0; x < GIF_WIDTH; x++) {
                int rgb = srcPixels[rowOffset + x];
                int dither = ((bayerRow[x & 3] - 8) * 14) >> 4; // subtle ordered dithering (-7..+6)
                int r = clampByte(((rgb >> 16) & 0xFF) + dither);
                int g = clampByte(((rgb >> 8) & 0xFF) + dither);
                int b = clampByte((rgb & 0xFF) + dither);
                int lutIdx = ((r >> 3) << 10) | ((g >> 3) << 5) | (b >> 3);
                dstPixels[rowOffset + x] = rgb555Lut[lutIdx];
            }
        }
        return indexed;
    }

    private static byte[] encodeAnimatedGif(BufferedImage[] frames, IndexColorModel colorModel) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("gif");
        if (!writers.hasNext()) {
            throw new IllegalStateException("No GIF ImageWriter available in this JVM.");
        }
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream(2 * 1024 * 1024);
             MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam writeParam = writer.getDefaultWriteParam();
            ImageTypeSpecifier imageType = ImageTypeSpecifier.createFromRenderedImage(frames[0]);

            IIOMetadata streamMeta = writer.getDefaultStreamMetadata(writeParam);
            writer.prepareWriteSequence(streamMeta);

            for (int i = 0; i < frames.length; i++) {
                IIOMetadata frameMeta = writer.getDefaultImageMetadata(imageType, writeParam);
                configureGifFrameMetadata(frameMeta, i == 0);
                writer.writeToSequence(new IIOImage(frames[i], null, frameMeta), writeParam);
            }
            writer.endWriteSequence();
            ios.flush();
            return baos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to encode animated parallax GIF", e);
        } finally {
            writer.dispose();
        }
    }

    private static void configureGifFrameMetadata(IIOMetadata metadata, boolean includeLoopExtension)
        throws IOException {
        String formatName = metadata.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(formatName);

        IIOMetadataNode gce = getOrCreateNode(root, "GraphicControlExtension");
        gce.setAttribute("disposalMethod", "none");
        gce.setAttribute("userInputFlag", "FALSE");
        gce.setAttribute("transparentColorFlag", "FALSE");
        gce.setAttribute("delayTime", Integer.toString(FRAME_DELAY_CS));
        gce.setAttribute("transparentColorIndex", "0");

        if (includeLoopExtension) {
            IIOMetadataNode appExtensions = getOrCreateNode(root, "ApplicationExtensions");
            IIOMetadataNode netscape = new IIOMetadataNode("ApplicationExtension");
            netscape.setAttribute("applicationID", "NETSCAPE");
            netscape.setAttribute("authenticationCode", "2.0");
            netscape.setUserObject(new byte[]{0x01, 0x00, 0x00}); // infinite loop
            appExtensions.appendChild(netscape);
        }

        metadata.setFromTree(formatName, root);
    }

    private static IIOMetadataNode getOrCreateNode(IIOMetadataNode root, String nodeName) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(nodeName)) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(nodeName);
        root.appendChild(node);
        return node;
    }

    private static int[] buildMedianCutPalette(int[][] sampleFrames, int maxColors) {
        // 5-bit RGB histogram (32,768 bins) captures the full color distribution fast
        int[] hist = new int[32768];
        for (int[] frame : sampleFrames) {
            for (int i = 0; i < frame.length; i += 2) {
                int rgb = frame[i];
                int key = (((rgb >> 19) & 0x1F) << 10)
                    | (((rgb >> 11) & 0x1F) << 5)
                    | ((rgb >> 3) & 0x1F);
                hist[key]++;
            }
        }

        int uniqueCount = 0;
        for (int count : hist) {
            if (count > 0) uniqueCount++;
        }

        int[] bins = new int[uniqueCount];
        int idx = 0;
        for (int k = 0; k < hist.length; k++) {
            if (hist[k] > 0) {
                bins[idx++] = k;
            }
        }

        if (uniqueCount == 0) {
            int[] fallback = new int[maxColors];
            Arrays.fill(fallback, 0);
            return fallback;
        }

        PriorityQueue<ColorBox> queue = new PriorityQueue<>(
            Comparator.comparingLong(ColorBox::priority).reversed()
        );
        queue.add(new ColorBox(bins, 0, uniqueCount, hist));

        while (queue.size() < maxColors) {
            ColorBox largest = queue.poll();
            if (largest == null || !largest.canSplit()) {
                if (largest != null) queue.add(largest);
                break;
            }
            ColorBox[] split = largest.split();
            queue.add(split[0]);
            queue.add(split[1]);
        }

        int[] palette = new int[maxColors];
        int p = 0;
        for (ColorBox box : queue) {
            if (p >= maxColors) break;
            palette[p++] = box.averageRgb();
        }
        while (p < maxColors) {
            palette[p++] = 0;
        }
        return palette;
    }

    private static IndexColorModel createIndexColorModel(int[] palette) {
        byte[] r = new byte[palette.length];
        byte[] g = new byte[palette.length];
        byte[] b = new byte[palette.length];
        for (int i = 0; i < palette.length; i++) {
            r[i] = (byte) ((palette[i] >> 16) & 0xFF);
            g[i] = (byte) ((palette[i] >> 8) & 0xFF);
            b[i] = (byte) (palette[i] & 0xFF);
        }
        return new IndexColorModel(8, palette.length, r, g, b);
    }

    private static byte[] buildRgb555Lut(int[] palette) {
        int[] pr = new int[palette.length];
        int[] pg = new int[palette.length];
        int[] pb = new int[palette.length];
        for (int i = 0; i < palette.length; i++) {
            pr[i] = (palette[i] >> 16) & 0xFF;
            pg[i] = (palette[i] >> 8) & 0xFF;
            pb[i] = palette[i] & 0xFF;
        }

        byte[] lut = new byte[32768];
        for (int r5 = 0; r5 < 32; r5++) {
            int r = (r5 << 3) | (r5 >> 2);
            for (int g5 = 0; g5 < 32; g5++) {
                int g = (g5 << 3) | (g5 >> 2);
                for (int b5 = 0; b5 < 32; b5++) {
                    int b = (b5 << 3) | (b5 >> 2);
                    int bestIdx = 0;
                    int bestDist = Integer.MAX_VALUE;
                    for (int i = 0; i < palette.length; i++) {
                        int dr = r - pr[i];
                        int dg = g - pg[i];
                        int db = b - pb[i];
                        // Perceptually weighted RGB distance
                        int dist = 2 * dr * dr + 4 * dg * dg + db * db;
                        if (dist < bestDist) {
                            bestDist = dist;
                            bestIdx = i;
                            if (dist == 0) break;
                        }
                    }
                    lut[(r5 << 10) | (g5 << 5) | b5] = (byte) bestIdx;
                }
            }
        }
        return lut;
    }

    private static int clampByte(int v) {
        return v < 0 ? 0 : (Math.min(v, 255));
    }

    private static final class ColorBox {
        private final int[] bins;
        private final int start;
        private final int end;
        private final int[] hist;
        private final int minR, maxR, minG, maxG, minB, maxB;
        private final long totalWeight;

        ColorBox(int[] bins, int start, int end, int[] hist) {
            this.bins = bins;
            this.start = start;
            this.end = end;
            this.hist = hist;

            int lMinR = 31, lMaxR = 0, lMinG = 31, lMaxG = 0, lMinB = 31, lMaxB = 0;
            long weight = 0;
            for (int i = start; i < end; i++) {
                int k = bins[i];
                int r = (k >> 10) & 0x1F;
                int g = (k >> 5) & 0x1F;
                int b = k & 0x1F;
                if (r < lMinR) lMinR = r;
                if (r > lMaxR) lMaxR = r;
                if (g < lMinG) lMinG = g;
                if (g > lMaxG) lMaxG = g;
                if (b < lMinB) lMinB = b;
                if (b > lMaxB) lMaxB = b;
                weight += hist[k];
            }
            this.minR = lMinR;
            this.maxR = lMaxR;
            this.minG = lMinG;
            this.maxG = lMaxG;
            this.minB = lMinB;
            this.maxB = lMaxB;
            this.totalWeight = weight;
        }

        boolean canSplit() {
            return (end - start) > 1 && (maxR > minR || maxG > minG || maxB > minB);
        }

        long priority() {
            if (!canSplit()) return 0;
            int span = Math.max(Math.max(maxR - minR, maxG - minG), maxB - minB);
            return totalWeight * span;
        }

        ColorBox[] split() {
            int rangeR = (maxR - minR) * 2;
            int rangeG = (maxG - minG) * 3;
            int rangeB = (maxB - minB);
            final int shift = (rangeG >= rangeR && rangeG >= rangeB) ? 5 : (rangeR >= rangeB ? 10 : 0);

            Integer[] boxed = new Integer[end - start];
            for (int i = start; i < end; i++) {
                boxed[i - start] = bins[i];
            }
            Arrays.sort(boxed, Comparator.comparingInt(k -> (k >> shift) & 0x1F));
            for (int i = start; i < end; i++) {
                bins[i] = boxed[i - start];
            }

            long half = totalWeight / 2;
            long accum = 0;
            int mid = start + 1;
            for (int i = start; i < end - 1; i++) {
                accum += hist[bins[i]];
                if (accum >= half) {
                    mid = i + 1;
                    break;
                }
            }
            return new ColorBox[]{
                new ColorBox(bins, start, mid, hist),
                new ColorBox(bins, mid, end, hist)
            };
        }

        int averageRgb() {
            long sumR = 0, sumG = 0, sumB = 0, weight = 0;
            for (int i = start; i < end; i++) {
                int k = bins[i];
                long w = hist[k];
                int r5 = (k >> 10) & 0x1F;
                int g5 = (k >> 5) & 0x1F;
                int b5 = k & 0x1F;
                sumR += w * ((r5 << 3) | (r5 >> 2));
                sumG += w * ((g5 << 3) | (g5 >> 2));
                sumB += w * ((b5 << 3) | (b5 >> 2));
                weight += w;
            }
            if (weight == 0) return 0;
            int r = (int) (sumR / weight);
            int g = (int) (sumG / weight);
            int b = (int) (sumB / weight);
            return (r << 16) | (g << 8) | b;
        }
    }
}
