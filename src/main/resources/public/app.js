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

(() => {
  'use strict';

  const state = {
    scenes: [],
    currentScene: null,
    layerEls: [],
    layerVisible: [],
    targetX: 0,
    targetY: 0,
    currentX: 0,
    currentY: 0,
    depthScale: 1.0,
    exploded: false,
    idleDrift: true,
    cinema: false,
    gyroEnabled: false,
    gyroBaseBeta: null,
    gyroBaseGamma: null,
    dragging: false,
    hasInteracted: false,
    activeJobId: null,
    lastStep: null,
    pollTimer: null
  };

  // DOM references
  const sceneStrip = document.getElementById('scene-strip');
  const stageFrame = document.getElementById('stage-frame');
  const stageWorld = document.getElementById('stage-world');
  const layerStack = document.getElementById('layer-stack');
  const sceneTitle = document.getElementById('scene-title');
  const sceneSubtitle = document.getElementById('scene-subtitle');
  const telemetryChip = document.getElementById('telemetry-chip');
  const inputModeChip = document.getElementById('input-mode-chip');
  const sceneCountPill = document.getElementById('scene-count-pill');
  const apiStatusPill = document.getElementById('api-status-pill');

  const btnGyro = document.getElementById('btn-gyro');
  const btnFullscreen = document.getElementById('btn-fullscreen');
  const btnFullscreenHud = document.getElementById('btn-fullscreen-hud');
  const btnPrevScene = document.getElementById('btn-prev-scene');
  const btnNextScene = document.getElementById('btn-next-scene');
  const btnExplode = document.getElementById('btn-explode');
  const btnDrift = document.getElementById('btn-drift');
  const btnCinema = document.getElementById('btn-cinema');
  const btnRecenter = document.getElementById('btn-recenter');
  const btnCopyLink = document.getElementById('btn-copy-link');
  const btnDownloadGif = document.getElementById('btn-download-gif');
  const stageOptionsDetails = document.getElementById('stage-options-details');
  const depthSlider = document.getElementById('depth-slider');
  const depthValue = document.getElementById('depth-value');
  const layerToggles = document.getElementById('layer-toggles');

  const composerForm = document.getElementById('composer-form');
  const promptInput = document.getElementById('prompt-input');
  const charCounter = document.getElementById('char-counter');
  const btnCheck = document.getElementById('btn-check');
  const btnGenerate = document.getElementById('btn-generate');

  const pipelinePanel = document.getElementById('pipeline-panel');
  const pipelineSteps = document.getElementById('pipeline-steps');
  const statusBanner = document.getElementById('status-banner');
  const statusMessage = document.getElementById('status-message');
  const verdictGrid = document.getElementById('verdict-grid');
  const metricNsfw = document.getElementById('metric-nsfw');
  const metricInjection = document.getElementById('metric-injection');
  const metricValid = document.getElementById('metric-valid');
  const barNsfw = document.getElementById('bar-nsfw');
  const barInjection = document.getElementById('bar-injection');
  const barValid = document.getElementById('bar-valid');

  function clamp(v, min, max) {
    return Math.max(min, Math.min(max, v));
  }

  function fileUrl(sceneId, fileName) {
    return `/api/scenes/${encodeURIComponent(sceneId)}/files/${encodeURIComponent(fileName)}`;
  }

  function scenePath(sceneId) {
    return `/scenes/${encodeURIComponent(sceneId)}`;
  }

  function sceneIdFromPathname() {
    const match = window.location.pathname.match(/^\/scenes\/([^/]+)\/?$/);
    if (!match) return null;
    try {
      return decodeURIComponent(match[1]);
    } catch {
      return match[1];
    }
  }

  let storageLabel = 'stored';

  function updateSceneCountPill() {
    const n = state.scenes.length;
    sceneCountPill.textContent = `${n} ${n === 1 ? 'scene' : 'scenes'} ${storageLabel}`;
  }

  async function loadHealth() {
    try {
      const res = await fetch('/api/health');
      const data = await res.json();
      if (data.storageMode === 'gcs') {
        storageLabel = 'in Cloud Storage';
      } else if (data.storageMode === 'local') {
        storageLabel = 'stored locally';
      }
      if (state.scenes.length > 0) {
        updateSceneCountPill();
      }
      if (data.apiKeyConfigured) {
        apiStatusPill.textContent = 'Decision 2 + Nano Banana 3 Ready';
        apiStatusPill.classList.add('is-ok');
      } else {
        apiStatusPill.textContent = 'GEMINI_API_KEY not set';
        apiStatusPill.classList.add('is-warn');
      }
    } catch {
      apiStatusPill.textContent = 'Backend unreachable';
      apiStatusPill.classList.add('is-warn');
    }
  }

  async function loadScenes(selectId = null, { historyMode = 'replace' } = {}) {
    try {
      const res = await fetch('/api/scenes');
      if (!res.ok) throw new Error('Failed to load scenes');
      state.scenes = await res.json();
      updateSceneCountPill();
      renderSceneStrip();

      if (state.scenes.length === 0) {
        sceneTitle.textContent = 'No scenes saved yet';
        sceneSubtitle.textContent = 'Describe a scene below to generate your first 4-layer banana parallax artwork.';
        layerStack.innerHTML = '';
        layerToggles.innerHTML = '';
        btnCopyLink.disabled = true;
        if (btnDownloadGif) btnDownloadGif.disabled = true;
        updateSceneNavButtons();
        return;
      }

      btnCopyLink.disabled = false;
      if (btnDownloadGif) btnDownloadGif.disabled = false;
      const target = (selectId && state.scenes.find(s => s.id === selectId))
        || (state.currentScene && state.scenes.find(s => s.id === state.currentScene.id))
        || state.scenes[0];
      selectScene(target.id, { historyMode });
    } catch (err) {
      sceneTitle.textContent = 'Could not load scenes';
      sceneSubtitle.textContent = err.message;
    }
  }

  function renderSceneStrip() {
    sceneStrip.innerHTML = '';
    for (const scene of state.scenes) {
      const link = document.createElement('a');
      link.href = scenePath(scene.id);
      link.className = 'scene-card' + (state.currentScene && state.currentScene.id === scene.id ? ' is-selected' : '');
      link.setAttribute('role', 'tab');
      link.setAttribute('aria-selected', state.currentScene && state.currentScene.id === scene.id ? 'true' : 'false');
      link.dataset.sceneId = scene.id;

      const thumb = document.createElement('img');
      thumb.className = 'scene-thumb';
      thumb.src = fileUrl(scene.id, 'scene.png');
      thumb.alt = scene.label;
      thumb.loading = 'lazy';

      const textWrap = document.createElement('span');
      textWrap.className = 'scene-card-text';

      const lbl = document.createElement('span');
      lbl.className = 'scene-card-label';
      lbl.textContent = scene.label;

      const meta = document.createElement('span');
      meta.className = 'scene-card-meta';
      meta.textContent = `${scene.layers ? scene.layers.length : 0} layers`;

      textWrap.append(lbl, meta);
      link.append(thumb, textWrap);
      link.addEventListener('click', (e) => {
        if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) {
          return;
        }
        e.preventDefault();
        selectScene(scene.id, { historyMode: 'push' });
      });
      sceneStrip.appendChild(link);
    }
  }

  function selectScene(sceneId, { historyMode = 'none' } = {}) {
    const scene = state.scenes.find(s => s.id === sceneId);
    if (!scene) return;
    state.currentScene = scene;

    // Sync dedicated scene URL and document title
    document.title = `${scene.title} — Banana Parallax Studio`;
    const targetUrl = scenePath(scene.id);
    if (historyMode === 'push' && window.location.pathname !== targetUrl) {
      window.history.pushState({ sceneId: scene.id }, '', targetUrl);
    } else if (historyMode === 'replace' && window.location.pathname !== targetUrl) {
      window.history.replaceState({ sceneId: scene.id }, '', targetUrl);
    }

    // Update film strip active highlight
    let selectedCard = null;
    for (const card of sceneStrip.querySelectorAll('.scene-card')) {
      const active = card.dataset.sceneId === sceneId;
      card.classList.toggle('is-selected', active);
      card.setAttribute('aria-selected', active ? 'true' : 'false');
      if (active) selectedCard = card;
    }
    if (selectedCard) {
      const stripRect = sceneStrip.getBoundingClientRect();
      const cardRect = selectedCard.getBoundingClientRect();
      if (cardRect.left < stripRect.left || cardRect.right > stripRect.right) {
        const targetLeft = selectedCard.offsetLeft - (sceneStrip.clientWidth - selectedCard.offsetWidth) / 2;
        sceneStrip.scrollTo({ left: Math.max(0, targetLeft), behavior: 'smooth' });
      }
    }
    updateSceneNavButtons();

    sceneTitle.textContent = scene.title;
    sceneSubtitle.textContent = scene.subtitle;

    // Build parallax layers
    layerStack.innerHTML = '';
    layerToggles.innerHTML = '';
    state.layerEls = [];
    state.layerVisible = [];

    const layers = scene.layers || [];
    layers.forEach((layer, idx) => {
      const img = document.createElement('img');
      img.className = 'parallax-layer';
      img.src = fileUrl(scene.id, layer.fileName);
      img.alt = layer.name;
      img.draggable = false;
      img.style.zIndex = String(idx + 1);
      layerStack.appendChild(img);

      state.layerEls.push({ el: img, info: layer });
      state.layerVisible.push(true);

      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'layer-chip';
      chip.setAttribute('aria-pressed', 'true');
      chip.innerHTML = `<span class="layer-idx">L${layer.index}</span><span></span>`;
      chip.lastElementChild.textContent = layer.name;
      chip.addEventListener('click', () => {
        state.layerVisible[idx] = !state.layerVisible[idx];
        img.classList.toggle('is-hidden-layer', !state.layerVisible[idx]);
        chip.classList.toggle('is-off', !state.layerVisible[idx]);
        chip.setAttribute('aria-pressed', state.layerVisible[idx] ? 'true' : 'false');
      });
      layerToggles.appendChild(chip);
    });
  }

  function updateSceneNavButtons() {
    if (!btnPrevScene || !btnNextScene) return;
    const count = state.scenes.length;
    const show = count > 1 && Boolean(state.currentScene);
    btnPrevScene.hidden = !show;
    btnNextScene.hidden = !show;
    if (!show) return;

    const idx = state.scenes.findIndex(s => s.id === state.currentScene.id);
    if (idx < 0) return;
    const prevScene = state.scenes[(idx - 1 + count) % count];
    const nextScene = state.scenes[(idx + 1) % count];
    btnPrevScene.setAttribute('aria-label', `Previous scene: ${prevScene.title}`);
    btnPrevScene.title = `Previous: ${prevScene.title}`;
    btnNextScene.setAttribute('aria-label', `Next scene: ${nextScene.title}`);
    btnNextScene.title = `Next: ${nextScene.title}`;
  }

  function stepScene(delta) {
    const count = state.scenes.length;
    if (count < 2 || !state.currentScene) return;
    const idx = state.scenes.findIndex(s => s.id === state.currentScene.id);
    const nextIdx = ((idx < 0 ? 0 : idx) + delta + count) % count;
    selectScene(state.scenes[nextIdx].id, { historyMode: 'push' });
  }

  if (btnPrevScene) btnPrevScene.addEventListener('click', () => stepScene(-1));
  if (btnNextScene) btnNextScene.addEventListener('click', () => stepScene(1));

  // Pointer & touch parallax input
  function updateTargetFromPointer(clientX, clientY) {
    const rect = stageFrame.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const nx = ((clientX - rect.left) / rect.width) * 2 - 1;
    const ny = ((clientY - rect.top) / rect.height) * 2 - 1;
    state.targetX = clamp(nx, -1, 1);
    state.targetY = clamp(ny, -1, 1);
    if (!state.hasInteracted) {
      state.hasInteracted = true;
      inputModeChip.classList.add('is-faded');
    }
  }

  stageFrame.addEventListener('pointerdown', (e) => {
    if (e.target.closest('button')) return;
    state.dragging = true;
    stageFrame.setPointerCapture(e.pointerId);
    updateTargetFromPointer(e.clientX, e.clientY);
  });

  stageFrame.addEventListener('pointermove', (e) => {
    if (state.gyroEnabled && !state.dragging) return;
    if (e.pointerType === 'mouse' || state.dragging) {
      updateTargetFromPointer(e.clientX, e.clientY);
    }
  });

  stageFrame.addEventListener('pointerup', (e) => {
    state.dragging = false;
    try { stageFrame.releasePointerCapture(e.pointerId); } catch {}
  });

  stageFrame.addEventListener('pointerleave', () => {
    state.dragging = false;
  });

  // Mobile Gyroscope (auto-enabled by default on devices with orientation sensors)
  let gyroUserDisabled = false;
  let gyroIosAutoPrompted = false;

  function getOrientationAxes(e) {
    const angle = (screen.orientation && typeof screen.orientation.angle === 'number')
      ? screen.orientation.angle
      : (typeof window.orientation === 'number' ? window.orientation : 0);
    if (angle === 90) {
      return { x: e.beta, y: -e.gamma };
    }
    if (angle === -90 || angle === 270) {
      return { x: -e.beta, y: e.gamma };
    }
    return { x: e.gamma, y: e.beta };
  }

  function activateGyro() {
    state.gyroBaseBeta = null;
    state.gyroBaseGamma = null;
    state.gyroEnabled = true;
    window.addEventListener('deviceorientation', onDeviceOrientation);
    btnGyro.classList.add('is-active');
    btnGyro.setAttribute('aria-pressed', 'true');
    inputModeChip.textContent = 'Gyroscope active — tilt device';
  }

  function deactivateGyro() {
    state.gyroEnabled = false;
    window.removeEventListener('deviceorientation', onDeviceOrientation);
    btnGyro.classList.remove('is-active');
    btnGyro.setAttribute('aria-pressed', 'false');
    inputModeChip.textContent = 'Drag or hover to explore depth';
  }

  function onDeviceOrientation(e) {
    if (gyroUserDisabled) return;
    if (e.gamma == null || e.beta == null) return;
    if (!state.gyroEnabled) {
      activateGyro();
    }
    if (state.dragging) return;
    const axes = getOrientationAxes(e);
    if (state.gyroBaseGamma == null || state.gyroBaseBeta == null) {
      state.gyroBaseGamma = axes.x;
      state.gyroBaseBeta = axes.y;
    }
    const dx = clamp((axes.x - state.gyroBaseGamma) / 26, -1, 1);
    const dy = clamp((axes.y - state.gyroBaseBeta) / 22, -1, 1);
    state.targetX = dx;
    state.targetY = dy;
  }

  async function requestAndEnableGyro() {
    if (typeof DeviceOrientationEvent !== 'undefined' && typeof DeviceOrientationEvent.requestPermission === 'function') {
      try {
        const perm = await DeviceOrientationEvent.requestPermission();
        if (perm !== 'granted') {
          inputModeChip.textContent = 'Gyroscope permission denied';
          return false;
        }
      } catch {
        inputModeChip.textContent = 'Gyroscope unavailable';
        return false;
      }
    }
    gyroUserDisabled = false;
    activateGyro();
    return true;
  }

  async function toggleGyro() {
    if (state.gyroEnabled) {
      gyroUserDisabled = true;
      deactivateGyro();
      return;
    }
    await requestAndEnableGyro();
  }

  function initDefaultGyro() {
    if (typeof DeviceOrientationEvent === 'undefined') return;
    if (typeof DeviceOrientationEvent.requestPermission === 'function') {
      // iOS requires a user gesture before prompting for motion access
      stageFrame.addEventListener('pointerdown', (e) => {
        if (gyroIosAutoPrompted || gyroUserDisabled || state.gyroEnabled) return;
        if (e.target.closest('button')) return;
        gyroIosAutoPrompted = true;
        requestAndEnableGyro();
      });
    } else {
      // Android / browsers without permission gate: activate as soon as a real sensor reading arrives
      window.addEventListener('deviceorientation', onDeviceOrientation);
    }
  }

  window.addEventListener('orientationchange', () => {
    state.gyroBaseBeta = null;
    state.gyroBaseGamma = null;
  });

  btnGyro.addEventListener('click', toggleGyro);

  btnExplode.addEventListener('click', () => {
    state.exploded = !state.exploded;
    stageFrame.classList.toggle('is-exploded', state.exploded);
    btnExplode.classList.toggle('is-active', state.exploded);
    btnExplode.setAttribute('aria-pressed', state.exploded ? 'true' : 'false');
  });

  btnDrift.addEventListener('click', () => {
    state.idleDrift = !state.idleDrift;
    btnDrift.classList.toggle('is-active', state.idleDrift);
    btnDrift.setAttribute('aria-pressed', state.idleDrift ? 'true' : 'false');
  });

  btnCinema.addEventListener('click', () => {
    state.cinema = !state.cinema;
    stageFrame.classList.toggle('is-cinema', state.cinema);
    btnCinema.classList.toggle('is-active', state.cinema);
    btnCinema.setAttribute('aria-pressed', state.cinema ? 'true' : 'false');
  });

  btnRecenter.addEventListener('click', () => {
    state.targetX = 0;
    state.targetY = 0;
    state.gyroBaseBeta = null;
    state.gyroBaseGamma = null;
  });

  depthSlider.addEventListener('input', () => {
    const pct = Number(depthSlider.value);
    state.depthScale = pct / 100;
    depthValue.textContent = `${pct}%`;
  });

  // Fullscreen (native API with iOS Safari pseudo-fullscreen fallback)
  function isFullscreenActive() {
    return document.fullscreenElement === stageFrame
      || document.webkitFullscreenElement === stageFrame
      || stageFrame.classList.contains('is-pseudo-fullscreen');
  }

  function syncFullscreenUi() {
    const active = isFullscreenActive();
    stageFrame.classList.toggle('is-fullscreen', active);
    if (btnFullscreen) {
      btnFullscreen.classList.toggle('is-active', active);
      btnFullscreen.setAttribute('aria-pressed', active ? 'true' : 'false');
      btnFullscreen.textContent = active ? 'Exit Fullscreen' : 'Fullscreen';
    }
    if (btnFullscreenHud) {
      btnFullscreenHud.classList.toggle('is-active', active);
      btnFullscreenHud.setAttribute('aria-pressed', active ? 'true' : 'false');
      btnFullscreenHud.setAttribute('aria-label', active ? 'Exit fullscreen' : 'Enter fullscreen');
    }
  }

  async function toggleFullscreen() {
    if (document.fullscreenElement === stageFrame) {
      await document.exitFullscreen().catch(() => {});
      syncFullscreenUi();
      return;
    }
    if (document.webkitFullscreenElement === stageFrame && document.webkitExitFullscreen) {
      document.webkitExitFullscreen();
      syncFullscreenUi();
      return;
    }
    if (stageFrame.classList.contains('is-pseudo-fullscreen')) {
      stageFrame.classList.remove('is-pseudo-fullscreen');
      syncFullscreenUi();
      return;
    }

    const req = stageFrame.requestFullscreen || stageFrame.webkitRequestFullscreen;
    if (typeof req === 'function') {
      try {
        await req.call(stageFrame);
        syncFullscreenUi();
        return;
      } catch {
        // Fall through to pseudo-fullscreen
      }
    }
    stageFrame.classList.add('is-pseudo-fullscreen');
    syncFullscreenUi();
  }

  if (btnFullscreen) btnFullscreen.addEventListener('click', toggleFullscreen);
  if (btnFullscreenHud) btnFullscreenHud.addEventListener('click', toggleFullscreen);
  document.addEventListener('fullscreenchange', syncFullscreenUi);
  document.addEventListener('webkitfullscreenchange', syncFullscreenUi);
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && stageFrame.classList.contains('is-pseudo-fullscreen')) {
      stageFrame.classList.remove('is-pseudo-fullscreen');
      syncFullscreenUi();
      return;
    }
    if (e.metaKey || e.ctrlKey || e.altKey) return;
    if (e.target && e.target.closest('input, textarea, select, [contenteditable]')) return;
    if (e.key === 'ArrowLeft') {
      e.preventDefault();
      stepScene(-1);
    } else if (e.key === 'ArrowRight') {
      e.preventDefault();
      stepScene(1);
    }
  });

  // Collapse secondary controls by default on mobile to maximize scene real estate
  if (stageOptionsDetails && window.matchMedia) {
    const desktopMq = window.matchMedia('(min-width: 820px)');
    const syncDrawer = (e) => {
      stageOptionsDetails.open = e.matches;
    };
    syncDrawer(desktopMq);
    desktopMq.addEventListener('change', syncDrawer);
  }

  let copyResetTimer = null;
  btnCopyLink.addEventListener('click', async () => {
    if (!state.currentScene) return;
    const url = new URL(scenePath(state.currentScene.id), window.location.origin).href;
    try {
      await navigator.clipboard.writeText(url);
      btnCopyLink.textContent = 'Copied!';
      btnCopyLink.classList.add('is-active');
    } catch {
      window.prompt('Copy scene URL:', url);
      return;
    }
    if (copyResetTimer) clearTimeout(copyResetTimer);
    copyResetTimer = setTimeout(() => {
      btnCopyLink.textContent = 'Copy Link';
      btnCopyLink.classList.remove('is-active');
    }, 1800);
  });

  let gifDownloading = false;
  let gifResetTimer = null;
  if (btnDownloadGif) {
    btnDownloadGif.addEventListener('click', async () => {
      if (gifDownloading || !state.currentScene) return;
      const target = state.currentScene;
      gifDownloading = true;
      if (gifResetTimer) clearTimeout(gifResetTimer);
      btnDownloadGif.disabled = true;
      btnDownloadGif.classList.add('is-busy');
      btnDownloadGif.classList.remove('is-active');
      btnDownloadGif.textContent = 'Generating GIF…';

      try {
        const res = await fetch(`/api/scenes/${encodeURIComponent(target.id)}/parallax.gif`);
        if (!res.ok) {
          throw new Error(`HTTP ${res.status}`);
        }
        const blob = await res.blob();
        const blobUrl = URL.createObjectURL(blob);
        const link = document.createElement('a');
        link.href = blobUrl;
        link.download = `${target.id}-parallax.gif`;
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(blobUrl), 10000);

        btnDownloadGif.textContent = 'GIF Downloaded!';
        btnDownloadGif.classList.add('is-active');
      } catch {
        btnDownloadGif.textContent = 'GIF Failed';
      } finally {
        gifDownloading = false;
        btnDownloadGif.disabled = false;
        btnDownloadGif.classList.remove('is-busy');
        gifResetTimer = setTimeout(() => {
          btnDownloadGif.textContent = 'Download GIF';
          btnDownloadGif.classList.remove('is-active');
        }, 2200);
      }
    });
  }

  window.addEventListener('popstate', () => {
    const id = sceneIdFromPathname();
    if (id && state.scenes.some(s => s.id === id)) {
      selectScene(id, { historyMode: 'none' });
    } else if (state.scenes.length > 0) {
      selectScene(state.scenes[0].id, { historyMode: 'none' });
    }
  });

  // Animation loop
  function renderFrame(ts) {
    let goalX = state.targetX;
    let goalY = state.targetY;

    if (state.idleDrift && !state.dragging && !state.gyroEnabled) {
      const t = ts * 0.00055;
      goalX = clamp(goalX + Math.sin(t) * 0.24, -1, 1);
      goalY = clamp(goalY + Math.cos(t * 0.78) * 0.14, -1, 1);
    }

    state.currentX += (goalX - state.currentX) * 0.09;
    state.currentY += (goalY - state.currentY) * 0.09;

    const maxShiftX = 44 * state.depthScale;
    const maxShiftY = 26 * state.depthScale;

    if (state.exploded) {
      const rotY = state.currentX * 22 + 12;
      const rotX = -state.currentY * 14 + 6;
      stageWorld.style.transform = `scale(0.84) rotateX(${rotX.toFixed(2)}deg) rotateY(${rotY.toFixed(2)}deg)`;
    } else {
      stageWorld.style.transform = 'none';
    }

    for (const item of state.layerEls) {
      const d = item.info.depth ?? 0.5;
      const tx = -state.currentX * maxShiftX * d;
      const ty = -state.currentY * maxShiftY * d;
      const overscan = state.exploded ? 1.0 : 1 + Math.min(0.18, d * 0.095 * state.depthScale);
      const tz = state.exploded ? (item.info.zSep ?? 0) : 0;
      item.el.style.transform = `translate3d(${tx.toFixed(2)}px, ${ty.toFixed(2)}px, ${tz}px) scale(${overscan.toFixed(4)})`;
    }

    const fmtX = (state.currentX >= 0 ? '+' : '') + state.currentX.toFixed(2);
    const fmtY = (state.currentY >= 0 ? '+' : '') + state.currentY.toFixed(2);
    telemetryChip.textContent = `X ${fmtX} · Y ${fmtY}`;

    requestAnimationFrame(renderFrame);
  }
  requestAnimationFrame(renderFrame);

  // Prompt Composer & Decision 2 Guardrail UI
  promptInput.addEventListener('input', () => {
    charCounter.textContent = `${promptInput.value.length} / 600`;
  });

  document.querySelectorAll('.preset-chip').forEach((chip) => {
    chip.addEventListener('click', () => {
      promptInput.value = chip.dataset.prompt || '';
      charCounter.textContent = `${promptInput.value.length} / 600`;
      promptInput.focus();
    });
  });

  function setBusy(busy) {
    btnCheck.disabled = busy;
    btnGenerate.disabled = busy;
    promptInput.disabled = busy;
  }

  function resetSteps() {
    pipelineSteps.querySelectorAll('.step-item').forEach((el) => {
      el.classList.remove('is-active', 'is-done', 'is-blocked');
    });
  }

  function setStepState(stepKey, cls) {
    const el = pipelineSteps.querySelector(`[data-step="${stepKey}"]`);
    if (el) el.classList.add(cls);
  }

  function renderVerdict(verdict) {
    if (!verdict) {
      verdictGrid.classList.add('is-hidden');
      return;
    }
    verdictGrid.classList.remove('is-hidden');

    const nsfwPct = Math.round((verdict.nsfwProbability || 0) * 100);
    const injPct = Math.round((verdict.injectionProbability || 0) * 100);
    const validPct = Math.round((verdict.validSceneProbability || 0) * 100);

    metricNsfw.textContent = `${nsfwPct}%`;
    barNsfw.style.width = `${nsfwPct}%`;
    barNsfw.className = 'metric-fill ' + (nsfwPct >= 45 ? 'is-risk' : 'is-safe');

    metricInjection.textContent = `${injPct}%`;
    barInjection.style.width = `${injPct}%`;
    barInjection.className = 'metric-fill ' + (injPct >= 45 ? 'is-risk' : 'is-safe');

    metricValid.textContent = `${validPct}%`;
    barValid.style.width = `${validPct}%`;
    barValid.className = 'metric-fill ' + (validPct < 30 ? 'is-risk' : 'is-safe');
  }

  function updateStatusBanner(text, tone = 'neutral') {
    statusMessage.textContent = text;
    statusBanner.classList.remove('is-ok', 'is-blocked');
    if (tone === 'ok') statusBanner.classList.add('is-ok');
    if (tone === 'blocked') statusBanner.classList.add('is-blocked');
  }

  const STEP_ORDER = ['safety', 'craft', 'paint', 'decompose'];

  function applyJobStatus(job) {
    pipelinePanel.classList.remove('is-hidden');
    resetSteps();
    renderVerdict(job.guardrail);

    switch (job.state) {
      case 'QUEUED':
      case 'CHECKING_SAFETY':
        state.lastStep = 'safety';
        setStepState('safety', 'is-active');
        updateStatusBanner(job.message || 'Checking with Gemini Decision 2…');
        break;
      case 'CRAFTING_PROMPT':
        state.lastStep = 'craft';
        setStepState('safety', 'is-done');
        setStepState('craft', 'is-active');
        updateStatusBanner(job.message);
        break;
      case 'GENERATING_SCENE':
        state.lastStep = 'paint';
        setStepState('safety', 'is-done');
        setStepState('craft', 'is-done');
        setStepState('paint', 'is-active');
        updateStatusBanner(job.message);
        break;
      case 'DECOMPOSING_LAYERS':
        state.lastStep = 'decompose';
        setStepState('safety', 'is-done');
        setStepState('craft', 'is-done');
        setStepState('paint', 'is-done');
        setStepState('decompose', 'is-active');
        updateStatusBanner(job.message);
        break;
      case 'COMPLETED':
        setStepState('safety', 'is-done');
        setStepState('craft', 'is-done');
        setStepState('paint', 'is-done');
        setStepState('decompose', 'is-done');
        updateStatusBanner(job.message, 'ok');
        break;
      case 'BLOCKED':
        setStepState('safety', 'is-blocked');
        updateStatusBanner(job.message || 'Blocked by Gemini Decision 2.', 'blocked');
        break;
      case 'FAILED': {
        const failedIdx = STEP_ORDER.indexOf(state.lastStep);
        if (failedIdx >= 0) {
          for (let i = 0; i < failedIdx; i++) {
            setStepState(STEP_ORDER[i], 'is-done');
          }
          setStepState(STEP_ORDER[failedIdx], 'is-blocked');
        }
        updateStatusBanner(job.error || job.message || 'Generation failed.', 'blocked');
        break;
      }
    }
  }

  btnCheck.addEventListener('click', async () => {
    const prompt = promptInput.value.trim();
    if (!prompt) {
      pipelinePanel.classList.remove('is-hidden');
      resetSteps();
      renderVerdict(null);
      updateStatusBanner('Enter a scene description first.', 'blocked');
      return;
    }

    setBusy(true);
    pipelinePanel.classList.remove('is-hidden');
    resetSteps();
    setStepState('safety', 'is-active');
    renderVerdict(null);
    updateStatusBanner('Evaluating prompt with Gemini Decision 2…');

    try {
      const res = await fetch('/api/scenes/check', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ prompt })
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.message || data.error || 'Safety check failed.');
      }
      resetSteps();
      renderVerdict(data);
      if (data.allowed) {
        setStepState('safety', 'is-done');
        updateStatusBanner(data.reason || 'Approved by Gemini Decision 2.', 'ok');
      } else {
        setStepState('safety', 'is-blocked');
        updateStatusBanner(data.reason || 'Blocked by Gemini Decision 2.', 'blocked');
      }
    } catch (err) {
      resetSteps();
      setStepState('safety', 'is-blocked');
      updateStatusBanner(err.message, 'blocked');
    } finally {
      setBusy(false);
    }
  });

  composerForm.addEventListener('submit', async (e) => {
    e.preventDefault();
    const prompt = promptInput.value.trim();
    if (!prompt) {
      pipelinePanel.classList.remove('is-hidden');
      resetSteps();
      renderVerdict(null);
      updateStatusBanner('Enter a scene description to generate.', 'blocked');
      return;
    }

    setBusy(true);
    state.lastStep = null;
    pipelinePanel.classList.remove('is-hidden');
    resetSteps();
    setStepState('safety', 'is-active');
    renderVerdict(null);
    updateStatusBanner('Submitting to Gemini Decision 2 guardrail…');

    try {
      const res = await fetch('/api/scenes/generate', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ prompt })
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data.error || data.message || 'Could not start generation.');
      }
      state.activeJobId = data.jobId;
      applyJobStatus(data);
      pollJob(data.jobId);
    } catch (err) {
      resetSteps();
      updateStatusBanner(err.message, 'blocked');
      setBusy(false);
    }
  });

  async function pollJob(jobId) {
    if (state.pollTimer) clearTimeout(state.pollTimer);
    try {
      const res = await fetch(`/api/jobs/${encodeURIComponent(jobId)}`);
      if (!res.ok) throw new Error('Job status unavailable.');
      const job = await res.json();
      applyJobStatus(job);

      if (job.state === 'COMPLETED') {
        setBusy(false);
        if (job.scene && job.scene.id) {
          await loadScenes(job.scene.id, { historyMode: 'push' });
          stageFrame.scrollIntoView({ behavior: 'smooth', block: 'center' });
        }
        return;
      }

      if (job.state === 'BLOCKED' || job.state === 'FAILED') {
        setBusy(false);
        return;
      }

      state.pollTimer = setTimeout(() => pollJob(jobId), 1200);
    } catch (err) {
      updateStatusBanner(err.message, 'blocked');
      setBusy(false);
    }
  }

  // Boot
  initDefaultGyro();
  loadHealth();
  loadScenes(sceneIdFromPathname(), { historyMode: 'replace' });
})();
