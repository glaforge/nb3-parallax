# Banana Parallax Studio (`nb3-parallax`)

An interactive **Micronaut 5** + **Java 25** web application that lets users describe any scene and generates a **4-layer registered parallax illustration** always starring **three anthropomorphic ripe yellow bananas**—powered by the [Gemini Interactions API Java SDK](https://github.com/glaforge/gemini-interactions-api-sdk) (`2.3.4`).

## Pipeline Architecture

1. **Front-Door Guardrail — Gemini Decision 1 (`gemini-decision-1`)**
   [`SafetyGuardrailService`](src/main/java/studio/service/SafetyGuardrailService.java) evaluates every user prompt with three calibrated `noul` checks (`is_nsfw`, `is_prompt_injection`, `is_valid_scene`) before any LLM or image generation runs, blocking NSFW requests, jailbreaks, or attempts to omit the bananas.
2. **Structured Scene Planning — Gemini 4 Hydrogen (`gemini-4-hydrogen`)**
   [`PromptCrafterService`](src/main/java/studio/service/PromptCrafterService.java) uses `GSchema` structured output to design a 4-plane widescreen parallax composition and enforces that the three bananas are always cast as the hero trio.
3. **Widescreen Hero Painting & 4-Layer Decomposition — Nano Banana 3 (`gemini-nano-banana-3`)**
   [`SceneGenerationService`](src/main/java/studio/service/SceneGenerationService.java) paints a `16:9` `1K` PNG master scene (`ThinkingLevel.HIGH`) and decomposes it into 4 full-canvas registered PNG layers (opaque Layer 0 + transparent RGBA Layers 1–3 via `interaction.outputImages()`).
4. **Local Scene Storage & Interactive 4-Layer Parallax Stage**
   [`SceneStorageService`](src/main/java/studio/service/SceneStorageService.java) persists scenes under `data/scenes/<id>/` (pre-seeded with **Wild West**, **Emerald Ireland**, **Paris Eiffel**, and **Santa's Village**). The Vanilla HTML/CSS/JS frontend supports pointer/touch panning, mobile gyroscope (`DeviceOrientationEvent`), 3D exploded layer inspection, per-layer toggles, depth control, and live Gemini Decision 1 probability bars.

## Prerequisites

- **Java 25**
- **Maven 3.9+**
- A Gemini API key (`GEMINI_API_KEY` or `STUDIO_API_KEY`)

## Running Locally

```bash
export GEMINI_API_KEY="your-api-key"
mvn mn:run
```

Then open **http://localhost:8080** in your browser.

You can customize the port or storage directory via environment variables:

```bash
STUDIO_PORT=8080 STUDIO_STORAGE_DIR=data/scenes mvn mn:run
```

Or build and run the shaded executable JAR:

```bash
mvn package
java -jar target/banana-parallax-studio-1.0.0.jar
```

## REST API Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/health` | Health status, API key status, and stored scene count |
| `GET` | `/api/scenes` | List all locally stored 4-layer scenes |
| `GET` | `/api/scenes/{id}` | Fetch metadata for a single scene |
| `GET` | `/api/scenes/{id}/files/{fileName}` | Serve `scene.png` or `layer_0.png`–`layer_3.png` |
| `POST` | `/api/scenes/check` | Run Gemini Decision 1 safety & prompt-injection check |
| `POST` | `/api/scenes/generate` | Start async 4-stage scene generation job (`202 Accepted`) |
| `GET` | `/api/jobs/{jobId}` | Poll generation job progress and Decision 1 verdict |
| `DELETE` | `/api/scenes/{id}` | Delete a locally stored scene |
