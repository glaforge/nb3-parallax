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

package studio.model;

import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Persisted metadata for a 4-layer parallax banana scene stored locally on disk.
 */
@Serdeable
public record SceneMetadata(
    String id,
    String label,
    String title,
    String subtitle,
    String userPrompt,
    String createdAt,
    List<LayerInfo> layers,
    @Nullable GuardrailVerdict guardrail
) {}
