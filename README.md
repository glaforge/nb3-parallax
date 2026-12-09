# Banana Parallax Studio (`nb3-parallax`)

An interactive **Micronaut 5** + **Java 25** web application that lets users describe any scene and generates a **4-layer registered parallax illustration** always starring **three anthropomorphic ripe yellow bananas**—powered by the [Gemini Interactions API Java SDK](https://github.com/glaforge/gemini-interactions-api-sdk) (`2.3.4`).

## Pipeline Architecture

1. **Front-Door Guardrail — Gemini Decision 1 (`gemini-decision-1`)**
   [`SafetyGuardrailService`](src/main/java/studio/service/SafetyGuardrailService.java) evaluates every user prompt with three calibrated `noul` checks (`is_nsfw`, `is_prompt_injection`, `is_valid_scene`) before any LLM or image generation runs, blocking NSFW requests, jailbreaks, or attempts to omit the bananas.
2. **Structured Scene Planning — Gemini 4 Hydrogen (`gemini-4-hydrogen`)**
   [`PromptCrafterService`](src/main/java/studio/service/PromptCrafterService.java) uses `GSchema` structured output to design a 4-plane widescreen parallax composition and enforces that the three bananas are always cast as the hero trio.
3. **Widescreen Hero Painting & 4-Layer Decomposition — Nano Banana 3 (`gemini-nano-banana-3`)**
   [`SceneGenerationService`](src/main/java/studio/service/SceneGenerationService.java) paints a `16:9` `1K` PNG master scene (`ThinkingLevel.HIGH`) and decomposes it into 4 full-canvas registered PNG layers (opaque Layer 0 + transparent RGBA Layers 1–3 via `interaction.outputImages()`).
4. **Scene Storage (Local or Google Cloud Storage) & Interactive 4-Layer Parallax Stage**
   [`SceneStorageService`](src/main/java/studio/service/SceneStorageService.java) persists scenes under `data/scenes/<id>/` locally (pre-seeded with **Wild West**, **Emerald Ireland**, **Paris Eiffel**, and **Santa's Village**) or in a Google Cloud Storage bucket when `STUDIO_GCS_BUCKET` is configured. The Vanilla HTML/CSS/JS frontend supports pointer/touch panning, mobile gyroscope (`DeviceOrientationEvent`), 3D exploded layer inspection, per-layer toggles, depth control, and live Gemini Decision 1 probability bars.

## Prerequisites

- **Java 25**
- **Maven 3.9+**
- A Gemini API key (`GEMINI_API_KEY`)

## Running Locally

```bash
export GEMINI_API_KEY="your-api-key"
mvn mn:run
```

Then open **http://localhost:8080** in your browser.

You can customize the port, storage directory, or admin password via environment variables:

```bash
PORT=8080 STUDIO_STORAGE_DIR=data/scenes STUDIO_ADMIN_PASSWORD="your-admin-password" mvn mn:run
```

- Each scene has its own shareable URL at `/scenes/{id}`.
- Scene deletion is moved to the hidden `/admin` page (not linked from the main UI) and protected by `STUDIO_ADMIN_PASSWORD` (both `/admin` and `DELETE /api/scenes/{id}` fail closed when `STUDIO_ADMIN_PASSWORD` is unset).

Or build and run the shaded executable JAR:

```bash
mvn package
java -jar target/banana-parallax-studio-1.0.0.jar
```

## Deploying to Cloud Run (Java 25, No Cloud Build)

You can deploy the prebuilt shaded JAR directly to Cloud Run on the managed `java25` runtime base image without invoking Cloud Build (using `--no-build` and `.gcloudignore`), with generated scenes persisted in Google Cloud Storage.

1. **Create a Cloud Storage bucket** (and optionally upload the pre-seeded scenes):

   ```bash
   gcloud storage buckets create gs://YOUR_GCS_BUCKET \
     --project=YOUR_PROJECT_ID \
     --location=YOUR_REGION \
     --uniform-bucket-level-access \
     --public-access-prevention

   gcloud storage cp --recursive data/scenes gs://YOUR_GCS_BUCKET/ \
     --project=YOUR_PROJECT_ID
   ```

2. **Build the shaded JAR locally**:

   ```bash
   mvn package
   ```

3. **Deploy to Cloud Run with `--no-build`, Java 25, Secret Manager, and a `.cloud.run` custom URL**:

   ```bash
   gcloud beta run deploy YOUR_SERVICE_NAME \
     --project=YOUR_PROJECT_ID \
     --region=YOUR_REGION \
     --source=. \
     --no-build \
     --base-image=java25 \
     --command=java \
     --args=-jar,target/banana-parallax-studio-1.0.0.jar \
     --domain=YOUR_SUBDOMAIN.cloud.run \
     --allow-unauthenticated \
     --memory=1Gi \
     --cpu=2 \
     --no-cpu-throttling \
     --session-affinity \
     --timeout=300 \
     --set-env-vars=STUDIO_GCS_BUCKET=YOUR_GCS_BUCKET,STUDIO_GCS_PREFIX=scenes,STUDIO_ADMIN_PASSWORD=YOUR_ADMIN_PASSWORD \
     --set-secrets=GEMINI_API_KEY=GEMINI_API_KEY:latest
   ```

   > **Note:** Ensure the Cloud Run runtime service account has access to `gs://YOUR_GCS_BUCKET` and `roles/secretmanager.secretAccessor` on the `GEMINI_API_KEY` secret. For production, you can also store `STUDIO_ADMIN_PASSWORD` in Secret Manager and bind it via `--set-secrets`. `.gcloudignore` restricts the `--no-build` upload strictly to `target/banana-parallax-studio-1.0.0.jar`.

## Routes & REST API Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/scenes/{id}` | Dedicated shareable URL for a specific 4-layer scene |
| `GET` | `/admin` | Hidden password-protected scene management console (`noindex`) |
| `GET` | `/api/health` | Health status, API key status, storage mode (`local` or `gcs`), and stored scene count |
| `GET` | `/api/scenes` | List all stored 4-layer scenes |
| `GET` | `/api/scenes/{id}` | Fetch metadata for a single scene |
| `GET` | `/api/scenes/{id}/files/{fileName}` | Serve `scene.png` or `layer_0.png`–`layer_3.png` |
| `POST` | `/api/scenes/check` | Run Gemini Decision 1 safety & prompt-injection check |
| `POST` | `/api/scenes/generate` | Start async 4-stage scene generation job (`202 Accepted`) |
| `GET` | `/api/jobs/{jobId}` | Poll generation job progress and Decision 1 verdict |
| `DELETE` | `/api/scenes/{id}` | Delete a stored scene (requires admin auth) |
| `POST` | `/api/admin/login` | Authenticate with `STUDIO_ADMIN_PASSWORD` and issue `HttpOnly` session cookie |
| `POST` | `/api/admin/logout` | Clear admin session cookie |
| `GET` | `/api/admin/scenes` | List stored scenes for admin console (requires admin auth) |
| `DELETE` | `/api/admin/scenes/{id}` | Delete a stored scene from admin console (requires admin auth) |
