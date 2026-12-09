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

  const loginSection = document.getElementById('admin-login-section');
  const dashboardSection = document.getElementById('admin-dashboard-section');
  const loginForm = document.getElementById('admin-login-form');
  const passwordInput = document.getElementById('admin-password');
  const btnTogglePassword = document.getElementById('btn-toggle-password');
  const btnLogin = document.getElementById('btn-login');
  const loginError = document.getElementById('login-error');
  const loginErrorText = document.getElementById('login-error-text');

  const btnLogout = document.getElementById('btn-logout');
  const btnRefresh = document.getElementById('btn-refresh');
  const storagePill = document.getElementById('admin-storage-pill');
  const countPill = document.getElementById('admin-count-pill');
  const feedbackBanner = document.getElementById('admin-feedback');
  const feedbackText = document.getElementById('admin-feedback-text');
  const emptyState = document.getElementById('admin-empty');
  const tableWrapper = document.getElementById('table-wrapper');
  const scenesBody = document.getElementById('admin-scenes-body');

  const deleteDialog = document.getElementById('delete-dialog');
  const deleteDialogTitle = document.getElementById('delete-dialog-title');
  const deleteDialogDesc = document.getElementById('delete-dialog-desc');

  let pendingDeleteScene = null;
  let scenes = [];

  const dateFormatter = new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium',
    timeStyle: 'short'
  });

  function fileUrl(sceneId, fileName) {
    return `/api/scenes/${encodeURIComponent(sceneId)}/files/${encodeURIComponent(fileName)}`;
  }

  function sceneUrl(sceneId) {
    return `/scenes/${encodeURIComponent(sceneId)}`;
  }

  function formatDate(iso) {
    if (!iso) return '—';
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? iso : dateFormatter.format(d);
  }

  function showLoginError(message) {
    loginErrorText.textContent = message;
    loginError.classList.remove('is-hidden');
  }

  function hideLoginError() {
    loginError.classList.add('is-hidden');
    loginErrorText.textContent = '';
  }

  function showFeedback(message, tone = 'ok') {
    feedbackText.textContent = message;
    feedbackBanner.classList.remove('is-hidden', 'is-ok', 'is-blocked');
    feedbackBanner.classList.add(tone === 'blocked' ? 'is-blocked' : 'is-ok');
  }

  function hideFeedback() {
    feedbackBanner.classList.add('is-hidden');
  }

  function showLoginView(configured) {
    dashboardSection.classList.add('is-hidden');
    btnLogout.classList.add('is-hidden');
    countPill.classList.add('is-hidden');
    loginSection.classList.remove('is-hidden');

    if (!configured) {
      passwordInput.disabled = true;
      btnLogin.disabled = true;
      btnTogglePassword.disabled = true;
      showLoginError('Admin access is disabled until STUDIO_ADMIN_PASSWORD is configured on the server.');
    } else {
      passwordInput.disabled = false;
      btnLogin.disabled = false;
      btnTogglePassword.disabled = false;
      passwordInput.focus();
    }
  }

  function showDashboardView() {
    loginSection.classList.add('is-hidden');
    dashboardSection.classList.remove('is-hidden');
    btnLogout.classList.remove('is-hidden');
    countPill.classList.remove('is-hidden');
  }

  function renderScenes() {
    scenesBody.innerHTML = '';
    const n = scenes.length;
    countPill.textContent = `${n} ${n === 1 ? 'scene' : 'scenes'}`;

    if (n === 0) {
      emptyState.classList.remove('is-hidden');
      tableWrapper.classList.add('is-hidden');
      return;
    }

    emptyState.classList.add('is-hidden');
    tableWrapper.classList.remove('is-hidden');

    for (const scene of scenes) {
      const tr = document.createElement('tr');

      // Col 1: Scene (row header)
      const th = document.createElement('th');
      th.scope = 'row';
      const cellWrap = document.createElement('div');
      cellWrap.className = 'admin-scene-cell';

      const thumb = document.createElement('img');
      thumb.className = 'admin-scene-thumb';
      thumb.src = fileUrl(scene.id, 'scene.png');
      thumb.alt = scene.label || scene.title || scene.id;
      thumb.loading = 'lazy';

      const info = document.createElement('div');
      info.className = 'admin-scene-info';

      const titleLink = document.createElement('a');
      titleLink.className = 'admin-scene-title';
      titleLink.href = sceneUrl(scene.id);
      titleLink.textContent = scene.title || scene.label || scene.id;

      const idCode = document.createElement('code');
      idCode.className = 'admin-scene-id';
      idCode.textContent = scene.id;

      info.append(titleLink, idCode);
      cellWrap.append(thumb, info);
      th.appendChild(cellWrap);

      // Col 2: Prompt
      const tdPrompt = document.createElement('td');
      tdPrompt.className = 'admin-prompt-cell';
      tdPrompt.textContent = scene.userPrompt || scene.subtitle || '—';

      // Col 3: Layers
      const tdLayers = document.createElement('td');
      tdLayers.className = 'admin-mono-cell';
      const layerCount = Array.isArray(scene.layers) ? scene.layers.length : 0;
      tdLayers.textContent = `${layerCount} layers`;

      // Col 4: Created
      const tdCreated = document.createElement('td');
      tdCreated.className = 'admin-mono-cell';
      tdCreated.textContent = formatDate(scene.createdAt);

      // Col 5: Actions
      const tdActions = document.createElement('td');
      const actionsWrap = document.createElement('div');
      actionsWrap.className = 'admin-row-actions';

      const openLink = document.createElement('a');
      openLink.className = 'ctrl-btn admin-nav-link';
      openLink.href = sceneUrl(scene.id);
      openLink.textContent = 'View';

      const delBtn = document.createElement('button');
      delBtn.type = 'button';
      delBtn.className = 'ctrl-btn ctrl-btn-danger';
      delBtn.textContent = 'Delete';
      delBtn.addEventListener('click', () => openDeleteConfirm(scene));

      actionsWrap.append(openLink, delBtn);
      tdActions.appendChild(actionsWrap);

      tr.append(th, tdPrompt, tdLayers, tdCreated, tdActions);
      scenesBody.appendChild(tr);
    }
  }

  function openDeleteConfirm(scene) {
    pendingDeleteScene = scene;
    deleteDialogTitle.textContent = `Delete "${scene.title || scene.id}"?`;
    deleteDialogDesc.textContent = `This permanently removes scene "${scene.id}" and all of its parallax layer images.`;
    deleteDialog.showModal();
  }

  deleteDialog.addEventListener('close', async () => {
    const choice = deleteDialog.returnValue;
    deleteDialog.returnValue = '';
    const target = pendingDeleteScene;
    pendingDeleteScene = null;

    if (choice !== 'delete' || !target) {
      return;
    }

    try {
      const res = await fetch(`/api/admin/scenes/${encodeURIComponent(target.id)}`, {
        method: 'DELETE'
      });
      if (res.status === 401 || res.status === 403) {
        showLoginView(true);
        showLoginError('Your admin session expired. Please sign in again.');
        return;
      }
      if (!res.ok && res.status !== 204) {
        throw new Error(`Delete failed (HTTP ${res.status})`);
      }
      scenes = scenes.filter(s => s.id !== target.id);
      renderScenes();
      showFeedback(`Deleted "${target.title || target.id}".`, 'ok');
    } catch (err) {
      showFeedback(err.message || 'Could not delete scene.', 'blocked');
    }
  });

  async function loadAdminScenes() {
    btnRefresh.disabled = true;
    try {
      const res = await fetch('/api/admin/scenes', { cache: 'no-store' });
      if (res.status === 401 || res.status === 403) {
        showLoginView(true);
        return;
      }
      if (!res.ok) {
        throw new Error(`Failed to load scenes (HTTP ${res.status})`);
      }
      scenes = await res.json();
      renderScenes();
    } catch (err) {
      showFeedback(err.message || 'Could not load scenes.', 'blocked');
    } finally {
      btnRefresh.disabled = false;
    }
  }

  btnTogglePassword.addEventListener('click', () => {
    const showing = passwordInput.type === 'text';
    passwordInput.type = showing ? 'password' : 'text';
    btnTogglePassword.textContent = showing ? 'Show' : 'Hide';
    btnTogglePassword.setAttribute('aria-pressed', showing ? 'false' : 'true');
  });

  loginForm.addEventListener('submit', async (e) => {
    e.preventDefault();
    hideLoginError();
    const password = passwordInput.value;
    if (!password) {
      passwordInput.focus();
      return;
    }

    btnLogin.disabled = true;
    try {
      const res = await fetch('/api/admin/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ password })
      });
      const data = await res.json().catch(() => ({}));
      if (!res.ok) {
        showLoginError(data.error || 'Invalid password.');
        passwordInput.select();
        return;
      }
      passwordInput.value = '';
      hideFeedback();
      showDashboardView();
      await loadAdminScenes();
    } catch (err) {
      showLoginError(err.message || 'Unable to sign in.');
    } finally {
      btnLogin.disabled = false;
    }
  });

  btnLogout.addEventListener('click', async () => {
    try {
      await fetch('/api/admin/logout', { method: 'POST' });
    } finally {
      scenes = [];
      scenesBody.innerHTML = '';
      hideFeedback();
      hideLoginError();
      showLoginView(true);
    }
  });

  btnRefresh.addEventListener('click', () => {
    hideFeedback();
    loadAdminScenes();
  });

  async function boot() {
    try {
      const res = await fetch('/api/admin/session', { cache: 'no-store' });
      const data = await res.json();
      if (data.storageMode) {
        storagePill.textContent = data.storageMode === 'gcs' ? 'Storage: Cloud Storage' : 'Storage: Local';
        storagePill.classList.remove('is-hidden');
      }
      if (data.authenticated) {
        showDashboardView();
        await loadAdminScenes();
      } else {
        showLoginView(Boolean(data.configured));
      }
    } catch {
      showLoginView(true);
      showLoginError('Could not reach backend server.');
    }
  }

  boot();
})();
