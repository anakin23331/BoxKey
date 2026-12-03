'use strict';

/* ============================================================
 * BoxKey LAN · app.js
 * ------------------------------------------------------------
 * 精简入口：会话/API、X25519 握手 + SAS 安全指纹授权、键盘、初始化。
 *
 * 加载顺序（由 LanWebAssets 统一内联）：
 *   crypto.js → i18n.js → ui-core.js → render-detail.js → render-boards.js → app.js
 * ============================================================ */

/* ============ 1. 会话配置 ============ */

const BOXKEY_CFG = (typeof window !== 'undefined' && window.__BOXKEY_CONFIG__) ? window.__BOXKEY_CONFIG__ : {};
const SALT = b64Dec(String(BOXKEY_CFG.salt || ''));
const SERVER_PUB = b64Dec(String(BOXKEY_CFG.serverPub || ''));
const ITERS = Number(BOXKEY_CFG.iterations) || 50000;

state.allowPush = !!BOXKEY_CFG.allowPush;

/* ============ 2. 会话 / API ============ */

function makeSessionError(message) {
  const err = new Error(message);
  err.sessionEnded = true;
  return err;
}

function wipeKeys() {
  if (!state.keys) return;
  if (state.keys.encKey) state.keys.encKey.fill(0);
  if (state.keys.macKey) state.keys.macKey.fill(0);
}

function endSession(message) {
  stopSasPoll();
  wipeKeys();
  state.keys = null;
  state.token = null;
  state.vault = null;
  state.fingerprint = '';
  state.revealed.clear();
  state.selectedId = null;
  state.visible = [];
  state.detailOpen = false;
  state.group = null;
  state.query = '';
  state.totpRings = [];
  state.sessionEndsAt = 0;
  state.aiKey = {};
  state.aiModel = {};
  state.aiSnippet = {};
  state.varValues = {};
  state.notesMode = {};
  closeModal();
  closeDrawer();
  showPairView(message || t('pair.sessionEnded'), true);
}

async function api(path, payload) {
  if (!state.keys || !state.token) throw makeSessionError(t('toast.notPaired'));
  const aad = path + ':' + state.token;
  const envelope = seal(state.keys, payload || {}, aad);
  let response;
  try {
    response = await fetch(path, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-BoxKey-Token': state.token
      },
      body: JSON.stringify(envelope)
    });
  } catch (e) {
    throw new Error(t('toast.netBroken'));
  }
  if (response.status === 401 || response.status === 503) {
    endSession(t('pair.sessionEnded'));
    throw makeSessionError(t('pair.sessionEnded'));
  }
  const text = await response.text();
  if (!response.ok) throw new Error(t('toast.httpError', { status: response.status }));
  let envelopeResponse;
  try {
    envelopeResponse = JSON.parse(text);
  } catch (e) {
    throw new Error(t('toast.badServerResponse'));
  }
  try {
    return openEnvelope(state.keys, envelopeResponse, aad);
  } catch (e) {
    throw new Error(t('toast.envelopeFailed'));
  }
}

function applySessionMeta(meta) {
  if (!meta) return;
  const expires = Number(meta.expiresInSec);
  if (isFinite(expires) && expires > 0) {
    const serverNow = Number(meta.serverTimeMs);
    const base = isFinite(serverNow) && serverNow > 0 ? serverNow : Date.now();
    state.sessionEndsAt = base + expires * 1000;
  }
}

async function loadVault(silent) {
  if (!state.token) return;
  const refreshBtn = document.getElementById('refresh-btn');
  if (refreshBtn) refreshBtn.classList.add('spinning');
  try {
    const data = await api('/api/vault', {});
    const v = data || {};
    state.vault = {
      accounts: Array.isArray(v.accounts) ? v.accounts : [],
      aiConfigs: Array.isArray(v.aiConfigs) ? v.aiConfigs : [],
      prompts: Array.isArray(v.prompts) ? v.prompts : [],
      totps: Array.isArray(v.totps) ? v.totps : []
    };
    if (typeof v.allowPush === 'boolean') state.allowPush = v.allowPush;
    applySessionMeta(v);
    renderAll();
    if (!silent) toast(t('toast.vaultRefreshed'), 'ok');
  } catch (e) {
    if (e && e.sessionEnded) return;
    toast(e && e.message ? e.message : t('toast.loadFailed'), 'error');
  } finally {
    if (refreshBtn) refreshBtn.classList.remove('spinning');
  }
}

async function refreshTotp() {
  if (!state.keys || !state.token || !state.vault) return;
  if (state.totpBusy || Date.now() < state.totpRetryAt) return;
  state.totpBusy = true;
  try {
    const data = await api('/api/totp', {});
    state.vault.totps = data && Array.isArray(data.totps) ? data.totps : [];
    renderTotpBoard();
    renderDetail();
  } catch (e) {
    if (e && e.sessionEnded) return;
    state.totpRetryAt = Date.now() + 5000;
  } finally {
    state.totpBusy = false;
  }
}

async function doLogout() {
  try {
    if (state.keys && state.token) await api('/api/logout', {});
  } catch (e) {
    // 本地状态无论如何都要清掉；服务端 token 会随 stop()/到期自动失效。
  }
  endSession('');
  setPairStatus(t('pair.disconnected'), false);
}

/* ============ 3. 配对页 / SAS 指纹授权 ============ */

function otpInputs() {
  return Array.prototype.slice.call(document.querySelectorAll('[data-otp]'));
}

function otpValue() {
  return otpInputs().map(function (input) { return input.value; }).join('');
}

function digitCount() {
  return otpValue().replace(/[^0-9]/g, '').length;
}

function syncOtpState() {
  const inputs = otpInputs();
  const value = otpValue();
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].classList.toggle('filled', !!inputs[i].value);
  }
  const btn = document.getElementById('pair-btn');
  if (btn) btn.disabled = state.pairing || value.length !== 6;
}

function fillOtp(digits) {
  const inputs = otpInputs();
  const clean = str(digits).replace(/[^0-9]/g, '').slice(0, 6);
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].value = i < clean.length ? clean.charAt(i) : '';
  }
  syncOtpState();
  const next = clean.length < 6 ? clean.length : 5;
  if (inputs[next]) inputs[next].focus();
  if (clean.length === 6) connect(clean);
}

function fillOtpSilently(digits) {
  const inputs = otpInputs();
  for (let i = 0; i < inputs.length; i++) {
    inputs[i].value = digits && digits.length > i ? digits.charAt(i) : '';
  }
  syncOtpState();
}

function setPairStatus(text, isError) {
  const node = document.getElementById('pair-status');
  if (!node) return;
  node.textContent = text || '';
  node.className = isError ? 'pair-status error' : 'pair-status';
}

function appHidden() {
  const app = document.getElementById('app-view');
  return !app || app.classList.contains('hidden');
}

function showSasPanel(show) {
  const form = document.getElementById('pair-form');
  const panel = document.getElementById('sas-panel');
  if (form) form.classList.toggle('hidden', !!show);
  if (panel) panel.classList.toggle('hidden', !show);
}

function renderSasCode(fingerprint) {
  const node = document.getElementById('sas-code');
  if (node) node.textContent = fingerprint || '----';
}

function showPairView(message, isError) {
  const app = document.getElementById('app-view');
  const pair = document.getElementById('pair-view');
  if (app) app.classList.add('hidden');
  if (pair) pair.classList.remove('hidden');
  showSasPanel(false);
  renderSasCode('');
  fillOtp('');
  setPairStatus(message || '', !!isError);
  const btn = document.getElementById('pair-btn');
  if (btn) {
    btn.disabled = true;
    btn.textContent = t('pair.submit');
  }
  state.pairing = false;
  syncOtpState();
  window.setTimeout(function () {
    const first = document.querySelector('[data-otp="0"]');
    if (first && appHidden()) first.focus();
  }, 60);
}

function showAppView() {
  const app = document.getElementById('app-view');
  const pair = document.getElementById('pair-view');
  if (pair) pair.classList.add('hidden');
  if (app) app.classList.remove('hidden');
  showSasPanel(false);
  state.nav = 'all';
  state.group = null;
  state.query = '';
  state.selectedId = null;
  state.detailOpen = false;
  const search = document.getElementById('search-input');
  if (search) search.value = '';
  renderAll();
}

function shakePairCard() {
  const card = document.querySelector('.pair-card');
  if (!card) return;
  card.classList.remove('shake');
  void card.offsetWidth;
  card.classList.add('shake');
  setTimeout(function () { card.classList.remove('shake'); }, 600);
}

function setPairingBusy(busy, label) {
  const btn = document.getElementById('pair-btn');
  if (!btn) return;
  clearNode(btn);
  if (busy) {
    btn.appendChild(el('span', 'spinner'));
    btn.appendChild(el('span', '', label || t('pair.deriving')));
  } else {
    btn.textContent = label || t('pair.submit');
  }
  syncOtpState();
}

function stopSasPoll() {
  if (state.sasPoll) {
    clearInterval(state.sasPoll);
    state.sasPoll = 0;
  }
}

function enterApp() {
  stopSasPoll();
  state.vault = null;
  fillOtpSilently('');
  setPairStatus('', false);
  showAppView();
  return loadVault(true);
}

/**
 * 单次 `/api/status` 轮询。
 *
 * AAD 固定为 `'/api/status:' + token`，与手机端的路径绑定口径一致；
 * 端点在授权前可能尚未就绪（404/503），此时按「继续等待」处理，不打断会话。
 */
async function pollSasOnce() {
  if (!state.sasPoll || !state.keys || !state.token) return;
  if (state.sasBusy) return;
  state.sasBusy = true;
  try {
    const aad = '/api/status:' + state.token;
    let response;
    try {
      response = await fetch('/api/status', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'X-BoxKey-Token': state.token
        },
        body: JSON.stringify(seal(state.keys, {}, aad))
      });
    } catch (e) {
      return;
    }
    if (response.status === 401 || response.status === 503) {
      stopSasPoll();
      endSession(t('pair.sessionEnded'));
      return;
    }
    if (!response.ok) return;
    let envelope;
    try {
      envelope = JSON.parse(await response.text());
    } catch (e) {
      return;
    }
    let result;
    try {
      result = openEnvelope(state.keys, envelope, aad);
    } catch (e) {
      return;
    }
    if (!result) return;
    if (result.rejected === true) {
      stopSasPoll();
      endSession(t('pair.rejected'));
      return;
    }
    if (result.approved === true) {
      stopSasPoll();
      state.fingerprint = str(result.fingerprint) || (state.keys && state.keys.fingerprint) || '';
      await enterApp();
    }
  } finally {
    state.sasBusy = false;
  }
}

function startSasPoll() {
  stopSasPoll();
  state.sasPoll = setInterval(function () { pollSasOnce(); }, 1000);
}

async function cancelPairing() {
  stopSasPoll();
  try {
    if (state.keys && state.token) await api('/api/logout', {});
  } catch (e) {
    // 忽略网络失败：本地密钥无论如何都会被擦除。
  }
  wipeKeys();
  state.keys = null;
  state.token = null;
  state.fingerprint = '';
  showSasPanel(false);
  showPairView(t('pair.sasCancelled'), false);
}

async function connect(pin) {
  if (state.pairing) return;
  const raw = str(pin);
  const clean = raw.replace(/[^0-9]/g, '');
  if (clean.length !== 6 || clean !== raw) {
    setPairStatus(t('pair.needPin'), true);
    shakePairCard();
    return;
  }
  state.pairing = true;
  setPairingBusy(true, t('pair.deriving'));
  setPairStatus(t('pair.derivingSub'), false);
  try {
    await new Promise(function (resolve) { setTimeout(resolve, 30); });

    /* 1) 临时 X25519 密钥对 → 与服务端静态公钥做 ECDH。 */
    const keyPair = generateX25519KeyPair();
    const clientPub = keyPair.publicKey;
    const shared = x25519(keyPair.privateKey, SERVER_PUB);
    keyPair.privateKey.fill(0);
    if (isAllZero(shared)) throw new Error(t('pair.sasMismatch'));

    /* 2) 混合 PIN（PBKDF2）+ ECDH 的 HKDF 派生，得到会话密钥与 SAS 指纹。 */
    const keys = deriveEcdhSessionKeys(shared, clean, SALT, clientPub, SERVER_PUB, ITERS);
    shared.fill(0);
    state.keys = keys;

    const clientPubB64 = b64Enc(clientPub);
    const pairAad = 'pair:' + clientPubB64;
    const envelope = seal(keys, { hello: 'boxkey' }, pairAad);

    let response;
    try {
      response = await fetch('/api/pair', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ cp: clientPubB64, e: envelope })
      });
    } catch (e) {
      throw new Error(t('pair.netFail'));
    }
    if (!response.ok) {
      if (response.status === 429) throw new Error(t('pair.locked'));
      if (response.status === 401) throw new Error(t('pair.wrongPin'));
      if (response.status === 503) throw new Error(t('pair.expired'));
      throw new Error(t('pair.httpFail', { status: response.status }));
    }
    let payload;
    try {
      payload = await response.json();
    } catch (e) {
      throw new Error(t('pair.badResponse'));
    }

    /* 3) 解封装 + 双向密钥确认：指纹必须与本地派生的完全一致。 */
    const result = openEnvelope(state.keys, payload, pairAad);
    if (!result || typeof result.token !== 'string' || result.token.length < 32) {
      throw new Error(t('pair.invalidResponse'));
    }
    if (str(result.fingerprint) && str(result.fingerprint) !== keys.fingerprint) {
      throw new Error(t('pair.sasMismatch'));
    }
    state.token = result.token;
    if (typeof result.allowPush === 'boolean') state.allowPush = result.allowPush;
    applySessionMeta(result);

    if (result.approved === true) {
      state.fingerprint = str(result.fingerprint) || keys.fingerprint;
      await enterApp();
      return;
    }

    /* 4) 需要手机端人工核对 SAS 指纹。 */
    state.fingerprint = '';
    renderSasCode(keys.fingerprint);
    showSasPanel(true);
    setPairStatus('', false);
    startSasPoll();
  } catch (e) {
    stopSasPoll();
    wipeKeys();
    state.keys = null;
    state.token = null;
    state.fingerprint = '';
    showSasPanel(false);
    const message = e && e.message ? e.message : t('pair.retry');
    setPairStatus(message, true);
    shakePairCard();
  } finally {
    state.pairing = false;
    setPairingBusy(false, t('pair.submit'));
    syncOtpState();
  }
}

/* ============ 4. 主题 / 语言联动 ============ */

/** i18n.js 切换语言后回调：刷新配对页按钮与所有动态区域。 */
function onLangChanged() {
  if (!state.token) {
    if (state.pairing) setPairingBusy(true, t('pair.deriving'));
    else {
      const btn = document.getElementById('pair-btn');
      if (btn) btn.textContent = t('pair.submit');
    }
    return;
  }
  renderAll();
  tickSession();
}

/* ============ 5. 键盘 ============ */

function isTypingTarget(target) {
  if (!target) return false;
  const tag = str(target.tagName).toUpperCase();
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true;
  return target.isContentEditable === true;
}

function searchInput() {
  if (state.nav === 'totp') return document.getElementById('totp-search');
  return document.getElementById('search-input');
}

function focusSearch() {
  if (appHidden()) return;
  const input = searchInput();
  if (input) {
    input.focus();
    if (input.select) input.select();
  }
}

function hideAllSecrets() {
  state.revealed.clear();
  renderDetail();
  toast(t('toast.secretsHidden'), 'ok');
}

function copyCurrentPrimary() {
  if (state.nav === 'totp' || state.nav === 'push') return;
  const entry = state.selectedId ? findEntry(state.selectedId) : null;
  if (!entry) return;
  const secret = primarySecret(entry);
  if (!secret) {
    toast(t('toast.noPrimary'), 'warn');
    return;
  }
  copyText(secret);
}

function onKeydown(event) {
  const typing = isTypingTarget(event.target);
  if (event.key === 'Escape') {
    if (state.modal) {
      closeModal();
      event.preventDefault();
      return;
    }
    if (state.drawerOpen) {
      closeDrawer();
      return;
    }
    const input = searchInput();
    if (input && input.value) {
      input.value = '';
      if (state.nav === 'totp') {
        state.totpQuery = '';
        renderTotpBoard();
      } else {
        state.query = '';
        renderList();
        renderDetail();
      }
      event.preventDefault();
    }
    return;
  }
  if ((event.ctrlKey || event.metaKey) && !event.altKey && str(event.key).toLowerCase() === 'k') {
    event.preventDefault();
    focusSearch();
    return;
  }
  if (typing || event.ctrlKey || event.metaKey || event.altKey) {
    if (typing) return;
  }
  if (appHidden() || state.modal) return;

  if (event.key === '/') {
    event.preventDefault();
    focusSearch();
    return;
  }
  if (event.key === '?') {
    event.preventDefault();
    if (state.modal === 'shortcuts') closeModal();
    else openShortcutsModal();
    return;
  }
  const hasSelection = str(window.getSelection && window.getSelection().toString()).length > 0;
  if (hasSelection) return;

  const key = str(event.key).toLowerCase();
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    if (state.nav === 'totp' || state.nav === 'push') return;
    event.preventDefault();
    moveSelection(event.key === 'ArrowDown' ? 1 : -1);
    return;
  }
  if (key === 'c') {
    event.preventDefault();
    copyCurrentPrimary();
    return;
  }
  if (key === 'h') {
    event.preventDefault();
    hideAllSecrets();
    return;
  }
  if (key === 'r') {
    event.preventDefault();
    loadVault(false);
  }
}

/* ============ 6. 事件绑定 ============ */

function bindPairInputs() {
  const otp = otpInputs();
  otp.forEach(function (input, index) {
    input.addEventListener('input', function () {
      const raw = input.value;
      const digits = raw.replace(/[^0-9]/g, '');
      if (!digits) {
        input.value = '';
        syncOtpState();
        return;
      }
      if (digits.length > 1) {
        fillOtp(otpValue().split('').slice(0, index).join('') + digits);
        return;
      }
      input.value = digits.charAt(0);
      syncOtpState();
      if (digitCount() === 6) {
        connect(otpValue());
        return;
      }
      if (index < otp.length - 1) otp[index + 1].focus();
    });
    input.addEventListener('keydown', function (event) {
      if (event.key === 'Backspace') {
        if (input.value) {
          input.value = '';
          syncOtpState();
          event.preventDefault();
          return;
        }
        if (index > 0) {
          event.preventDefault();
          otp[index - 1].focus();
          otp[index - 1].value = '';
          syncOtpState();
        }
        return;
      }
      if (event.key === 'ArrowLeft' && index > 0) {
        event.preventDefault();
        otp[index - 1].focus();
        return;
      }
      if (event.key === 'ArrowRight' && index < otp.length - 1) {
        event.preventDefault();
        otp[index + 1].focus();
        return;
      }
      if (event.key === 'Enter') {
        event.preventDefault();
        connect(otpValue());
      }
    });
    input.addEventListener('paste', function (event) {
      event.preventDefault();
      let text = '';
      try {
        text = (event.clipboardData || window.clipboardData).getData('text') || '';
      } catch (e) {
        text = '';
      }
      fillOtp(text);
    });
    input.addEventListener('focus', function () {
      input.select();
    });
  });

  const pairBtn = document.getElementById('pair-btn');
  if (pairBtn) pairBtn.addEventListener('click', function () { connect(otpValue()); });
  const sasCancel = document.getElementById('sas-cancel');
  if (sasCancel) sasCancel.addEventListener('click', cancelPairing);
}

function bindEvents() {
  bindPairInputs();

  const pairTheme = document.getElementById('pair-theme-btn');
  if (pairTheme) pairTheme.addEventListener('click', toggleTheme);
  const themeBtn = document.getElementById('theme-btn');
  if (themeBtn) themeBtn.addEventListener('click', toggleTheme);

  const search = document.getElementById('search-input');
  if (search) {
    search.addEventListener('input', function () {
      state.query = search.value;
      renderList();
      renderSidebar();
      renderDetail();
    });
  }
  const clearBtn = document.getElementById('search-clear');
  if (clearBtn) {
    clearBtn.addEventListener('click', function () {
      if (search) search.value = '';
      state.query = '';
      renderList();
      renderSidebar();
      renderDetail();
      if (search) search.focus();
    });
  }
  const sort = document.getElementById('sort-select');
  if (sort) {
    sort.value = state.sort;
    sort.addEventListener('change', function () {
      state.sort = sort.value;
      renderList();
      renderDetail();
    });
  }
  const sideSearch = document.getElementById('side-search');
  if (sideSearch) {
    sideSearch.addEventListener('click', function () {
      if (window.innerWidth < 1024) closeDrawer();
      focusSearch();
    });
  }
  const totpSearch = document.getElementById('totp-search');
  if (totpSearch) {
    totpSearch.addEventListener('input', function () {
      state.totpQuery = totpSearch.value;
      renderTotpBoard();
    });
  }
  const syncBtn = document.getElementById('totp-sync');
  if (syncBtn) {
    syncBtn.addEventListener('click', function () {
      state.totpRetryAt = 0;
      refreshTotp();
      toast(t('board.syncing'), 'ok');
    });
  }
  const refreshBtn = document.getElementById('refresh-btn');
  if (refreshBtn) refreshBtn.addEventListener('click', function () { loadVault(false); });
  const mRefresh = document.getElementById('m-refresh-btn');
  if (mRefresh) mRefresh.addEventListener('click', function () { loadVault(false); });
  const hideBtn = document.getElementById('hide-all-btn');
  if (hideBtn) hideBtn.addEventListener('click', hideAllSecrets);
  const shortcutBtn = document.getElementById('shortcut-btn');
  if (shortcutBtn) shortcutBtn.addEventListener('click', openShortcutsModal);

  function confirmLogout() {
    if (window.confirm(t('tool.logoutConfirm'))) doLogout();
  }
  const logoutBtn = document.getElementById('logout-btn');
  if (logoutBtn) logoutBtn.addEventListener('click', confirmLogout);
  const mLogout = document.getElementById('m-logout-btn');
  if (mLogout) mLogout.addEventListener('click', confirmLogout);

  const drawerToggle = document.getElementById('drawer-toggle');
  if (drawerToggle) drawerToggle.addEventListener('click', openDrawer);
  const drawerClose = document.getElementById('drawer-close');
  if (drawerClose) drawerClose.addEventListener('click', closeDrawer);
  const backdrop = document.getElementById('drawer-backdrop');
  if (backdrop) backdrop.addEventListener('click', closeDrawer);
  const mSearch = document.getElementById('m-search-btn');
  if (mSearch) mSearch.addEventListener('click', focusSearch);

  const pushClear = document.getElementById('push-clear');
  if (pushClear) pushClear.addEventListener('click', resetPushForm);
  const pushSubmit = document.getElementById('push-submit');
  if (pushSubmit) pushSubmit.addEventListener('click', submitPush);

  bindLangToggle();
  document.addEventListener('keydown', onKeydown);

  window.addEventListener('resize', function () {
    const pane = document.getElementById('master-view');
    if (pane) pane.classList.toggle('detail-open', !!state.detailOpen);
    if (window.innerWidth >= 1024) closeDrawer();
  });
}

/* ============ 7. 会话倒计时 / 静态图标 ============ */

function tickSession() {
  const node = document.getElementById('session-remain');
  if (!node) return;
  if (!state.token || !state.sessionEndsAt) {
    node.textContent = t('side.remainIdle');
    node.className = 'enc-remain';
    return;
  }
  const left = Math.max(0, Math.round((state.sessionEndsAt - Date.now()) / 1000));
  const mm = Math.floor(left / 60);
  const ss = left % 60;
  const text = (mm < 10 ? '0' + mm : String(mm)) + ':' + (ss < 10 ? '0' + ss : String(ss));
  node.textContent = t('side.remain', { time: text });
  node.className = 'enc-remain' + (left < 60 ? ' danger' : (left < 120 ? ' warn' : ''));
}

function paintStaticIcons() {
  const map = {
    'pair-logo': ['brand', 36],
    'side-logo': ['brand', 22],
    'pair-shield': ['shield', 14],
    'drawer-close': ['x', 16],
    'drawer-toggle': ['menu', 17],
    'refresh-btn': ['refresh', 15],
    'hide-all-btn': ['eye-off', 15],
    'shortcut-btn': ['keyboard', 15],
    'logout-btn': ['logout', 15],
    'm-search-btn': ['search', 16],
    'm-refresh-btn': ['refresh', 16],
    'm-logout-btn': ['logout', 16],
    'search-ico': ['search', 14],
    'search-clear': ['x', 12],
    'totp-search-ico': ['search', 14],
    'side-search-ico': ['search', 13],
    'push-log-ico': ['inbox', 13],
    'push-note-ico': ['shield', 14],
    'sas-ico': ['fingerprint', 15]
  };
  for (const id in map) {
    if (!Object.prototype.hasOwnProperty.call(map, id)) continue;
    const node = document.getElementById(id);
    if (!node) continue;
    const spec = map[id];
    if (spec[0] === 'brand') node.appendChild(brandMark(spec[1]));
    else node.appendChild(svgIcon(spec[0], spec[1]));
  }
  applyTheme(currentTheme());
}

/* ============ 8. 启动 ============ */

function init() {
  applyTheme(readTheme());
  paintStaticIcons();
  applyStaticI18n();
  bindEvents();
  setInterval(function () {
    tickTotp();
    tickSession();
  }, 1000);
  tickSession();
  syncOtpState();

  const hash = location.hash || '';
  const match = hash.match(/#p=([0-9]{6})/);
  if (match) {
    const pin = match[1];
    // 立刻从地址栏抹掉 PIN：避免被历史记录、截图或后续请求的 Referer 带出。
    history.replaceState(null, '', '/');
    fillOtp(pin);
    return;
  }
  const first = document.querySelector('[data-otp="0"]');
  if (first) first.focus();
}

init();
