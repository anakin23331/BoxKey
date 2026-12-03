'use strict';

/* ============================================================
 * BoxKey LAN · render-boards.js
 * ------------------------------------------------------------
 * 侧栏 / 主列表 / 2FA 看板 / 推送工作室。
 * 依赖 ui-core.js（DOM 基元、state、toast）与 render-detail.js（数据模型）。
 * ============================================================ */

/* ============ 1. 侧栏 ============ */

function renderSidebar() {
  const nav = document.getElementById('nav');
  if (!nav) return;
  clearNode(nav);
  const pinnedAvailable = hasPinned();
  const available = [];
  for (let i = 0; i < NAV_DEFS.length; i++) {
    const def = NAV_DEFS[i];
    if (!def.sep && def.id === 'pinned' && !pinnedAvailable) continue;
    if (!def.sep && def.id === 'push' && !state.allowPush) continue;
    available.push(def);
  }
  if (available.length && available[available.length - 1].sep) available.pop();
  for (let i = 0; i < available.length; i++) {
    const def = available[i];
    if (def.sep) {
      nav.appendChild(el('div', 'side-sep'));
      continue;
    }
    const item = el('button', 'nav-item' + (state.nav === def.id ? ' active' : ''));
    item.type = 'button';
    item.setAttribute('data-nav', def.id);
    item.appendChild(iconSlot(def.icon, 15, 'nav-ico'));
    item.appendChild(el('span', 'nav-label', t(def.labelKey)));
    if (def.live) item.appendChild(el('span', 'dot-live'));
    if (def.id !== 'push') item.appendChild(el('span', 'nav-count', String(countFor(def.id))));
    item.addEventListener('click', function () { setNav(def.id); });
    nav.appendChild(item);
  }

  const groupsRoot = document.getElementById('side-groups');
  if (groupsRoot) {
    clearNode(groupsRoot);
    const hideGroups = state.nav === 'totp' || state.nav === 'push';
    const groups = hideGroups ? [] : groupsOfScope();
    if (groups.length) {
      groupsRoot.appendChild(el('div', 'side-label', t('side.groups')));
      const allRow = el('button', 'group-item' + (state.group === null ? ' active' : ''));
      allRow.type = 'button';
      allRow.appendChild(iconSlot('all', 13, 'nav-ico'));
      allRow.appendChild(el('span', 'nav-label', t('side.allGroups')));
      const scopeCount = entriesForNav(state.nav).filter(function (e) {
        return matches(state.query.trim(), searchPartsOf(e));
      }).length;
      allRow.appendChild(el('span', 'nav-count', String(scopeCount)));
      allRow.addEventListener('click', function () { setGroup(null); });
      groupsRoot.appendChild(allRow);
      groups.forEach(function (group) {
        const row = el('button', 'group-item' + (state.group === group ? ' active' : ''));
        row.type = 'button';
        row.appendChild(iconSlot('folder', 13, 'nav-ico'));
        row.appendChild(el('span', 'nav-label', group));
        const count = entriesForNav(state.nav).filter(function (e) {
          return (str(e.item.groupName) || t('side.ungrouped')) === group && matches(state.query.trim(), searchPartsOf(e));
        }).length;
        row.appendChild(el('span', 'nav-count', String(count)));
        row.addEventListener('click', function () { setGroup(group); });
        groupsRoot.appendChild(row);
      });
    } else if (!hideGroups) {
      groupsRoot.appendChild(el('div', 'side-label', t('side.groups')));
      groupsRoot.appendChild(el('div', 'group-empty', t('side.noGroups')));
    }
  }

  paintSessionChip();

  const title = document.getElementById('mobile-title');
  if (title) {
    title.textContent = state.group ? navLabel(state.nav) + ' · ' + state.group : navLabel(state.nav);
  }
}

/** 侧栏加密状态卡：已验证后展示指纹 chip。 */
function paintSessionChip() {
  const chip = document.getElementById('session-fingerprint');
  if (!chip) return;
  if (state.fingerprint) {
    chip.textContent = t('pair.verified') + ' · ' + state.fingerprint;
    chip.classList.remove('hidden');
  } else {
    chip.textContent = '';
    chip.classList.add('hidden');
  }
}

function setNav(id) {
  if (id === 'push' && !state.allowPush) return;
  state.nav = id;
  state.group = null;
  state.query = '';
  state.detailOpen = false;
  state.selectedId = null;
  const search = document.getElementById('search-input');
  if (search) {
    search.value = '';
    search.classList.remove('hidden');
  }
  const totpSearch = document.getElementById('totp-search');
  if (totpSearch) totpSearch.value = '';
  state.totpQuery = '';
  closeDrawer();
  renderAll();
  if (id === 'totp') {
    const input = document.getElementById('totp-search');
    if (input && window.innerWidth >= 1024) input.focus();
  }
}

function setGroup(group) {
  state.group = group;
  state.selectedId = null;
  renderAll();
}

function renderAll() {
  renderSidebar();
  const totpView = document.getElementById('totp-view');
  const pushView = document.getElementById('push-view');
  const masterView = document.getElementById('master-view');
  const isTotp = state.nav === 'totp';
  const isPush = state.nav === 'push';
  if (totpView) totpView.classList.toggle('hidden', !isTotp);
  if (pushView) pushView.classList.toggle('hidden', !isPush);
  if (masterView) masterView.classList.toggle('hidden', isTotp || isPush);
  if (isTotp) {
    renderTotpBoard();
    return;
  }
  if (isPush) {
    renderPushStudio();
    return;
  }
  renderList();
  renderDetail();
}

/* ============ 2. 主列表 ============ */

function renderList() {
  const listRoot = document.getElementById('item-list');
  const countNode = document.getElementById('list-count');
  if (!listRoot) return;
  const list = visibleEntries();
  state.visible = list;
  clearNode(listRoot);

  if (countNode) countNode.textContent = t('list.count', { n: list.length });

  const clearBtn = document.getElementById('search-clear');
  if (clearBtn) clearBtn.classList.toggle('hidden', !state.query);

  const search = document.getElementById('search-input');
  if (search) {
    const placeholder = state.nav === 'prompts'
      ? t('list.searchPrompts')
      : (state.nav === 'ai' ? t('list.searchAi') : t('list.searchAll'));
    if (search.placeholder !== placeholder) search.placeholder = placeholder;
  }

  if (!list.length) {
    state.selectedId = null;
    const empty = el('div', 'empty-state');
    empty.appendChild(svgIcon(state.query || state.group ? 'search' : 'inbox', 26));
    empty.appendChild(el('div', 'empty-title', state.query || state.group ? t('empty.noMatch') : t('empty.noVault')));
    empty.appendChild(el('div', 'empty-sub', state.query ? t('empty.noMatchSub') : t('empty.noVaultSub')));
    listRoot.appendChild(empty);
    return;
  }

  const selectedVisible = list.some(function (e) { return e.id === state.selectedId; });
  if (!selectedVisible) {
    if (window.innerWidth >= 768 || state.detailOpen) {
      state.selectedId = list[0].id;
    } else {
      state.selectedId = null;
    }
  }

  list.forEach(function (entry) {
    listRoot.appendChild(buildRow(entry));
  });
}

function buildRow(entry) {
  const row = el('div', 'item-row' + (entry.id === state.selectedId ? ' selected' : ''));
  row.setAttribute('role', 'button');
  row.setAttribute('tabindex', '0');
  row.setAttribute('data-id', entry.id);
  const showType = state.nav === 'all' || state.nav === 'pinned';
  row.appendChild(monogram(titleOf(entry), entry.type, 38, showType));

  const main = el('div', 'row-main');
  const line = el('div', 'row-line');
  line.appendChild(el('span', 'row-title', titleOf(entry)));
  if (entry.item.pinned === true) line.appendChild(iconSlot('pinned', 11, 'row-star'));
  main.appendChild(line);
  main.appendChild(el('div', 'row-sub', subtitleOf(entry)));
  row.appendChild(main);

  const quick = iconButton('copy', entry.type === 'totp' ? t('list.copyCode') : t('list.copyPrimary'), function (event) {
    event.stopPropagation();
    copyText(primarySecret(entry));
  }, 'row-copy', 14);
  row.appendChild(quick);

  row.addEventListener('click', function () { selectEntry(entry.id, true); });
  return row;
}

function selectEntry(id, openDetail) {
  if (state.selectedId !== id) {
    state.selectedId = id;
    state.varValues = {};
    state.notesMode = {};
  }
  if (openDetail) state.detailOpen = true;
  const pane = document.getElementById('master-view');
  if (pane) pane.classList.toggle('detail-open', !!state.detailOpen);
  renderList();
  renderDetail();
  scrollSelectedIntoView();
  renderSidebar();
}

function renderListSelection() {
  const listRoot = document.getElementById('item-list');
  if (!listRoot) return;
  const rows = listRoot.querySelectorAll('.item-row');
  for (let i = 0; i < rows.length; i++) {
    rows[i].classList.toggle('selected', rows[i].getAttribute('data-id') === state.selectedId);
  }
}

function scrollSelectedIntoView() {
  const listRoot = document.getElementById('item-list');
  if (!listRoot) return;
  const node = listRoot.querySelector('.item-row.selected');
  if (!node) return;
  const top = node.offsetTop;
  const bottom = top + node.offsetHeight;
  if (top < listRoot.scrollTop) listRoot.scrollTop = top - 6;
  else if (bottom > listRoot.scrollTop + listRoot.clientHeight) {
    listRoot.scrollTop = bottom - listRoot.clientHeight + 6;
  }
}

function moveSelection(delta) {
  if (state.nav === 'totp' || state.nav === 'push') return;
  const list = state.visible;
  if (!list.length) return;
  let index = -1;
  for (let i = 0; i < list.length; i++) {
    if (list[i].id === state.selectedId) { index = i; break; }
  }
  let next = index + delta;
  if (index < 0) next = 0;
  if (next < 0) next = 0;
  if (next > list.length - 1) next = list.length - 1;
  selectEntry(list[next].id, state.detailOpen || window.innerWidth >= 768);
}

/* ============ 3. 2FA 看板 ============ */

function renderTotpBoard() {
  const root = document.getElementById('totp-grid');
  if (!root) return;
  clearNode(root);
  state.totpRings = [];
  const list = (state.vault && state.vault.totps) || [];
  const query = state.totpQuery.trim();
  const filtered = list.filter(function (item) {
    return matches(query, [item.issuer, item.account, item.groupName]);
  });

  if (!filtered.length) {
    const empty = el('div', 'empty-state');
    empty.style.gridColumn = '1 / -1';
    empty.style.padding = '64px 24px';
    empty.appendChild(svgIcon(query ? 'search' : 'totp', 28));
    empty.appendChild(el('div', 'empty-title', query ? t('board.noMatch') : t('board.noTotp')));
    empty.appendChild(el('div', 'empty-sub', query ? t('board.noMatchSub') : t('board.noTotpSub')));
    root.appendChild(empty);
    return;
  }

  filtered.forEach(function (item) {
    root.appendChild(buildTotpCard(item));
  });
}

function buildTotpCard(item) {
  const card = el('div', 'totp-card');
  const hd = el('div', 'totp-hd');
  hd.appendChild(monogram(str(item.issuer) || str(item.account), '', 34, false));
  const hdMain = el('div', 'totp-hd-main');
  hdMain.appendChild(el('div', 'totp-issuer', str(item.issuer) || t('board.totpIssuer')));
  hdMain.appendChild(el('div', 'totp-account', str(item.account) || t('board.totpNoAccount')));
  hd.appendChild(hdMain);
  if (item.pinned === true) hd.appendChild(iconSlot('pinned', 12, 'row-star'));
  card.appendChild(hd);

  const codeRow = el('button', 'totp-code-row');
  codeRow.type = 'button';
  codeRow.title = t('board.totpCopyHint');
  codeRow.appendChild(el('div', 'totp-code', str(item.formatted) || formatCode(str(item.code)) || '------'));
  codeRow.appendChild(totpRing(item, false));
  let flashTimer = 0;
  codeRow.addEventListener('click', async function () {
    const ok = await copyText(str(item.code), true);
    if (ok) {
      toast(t('board.totpCodeCopied'), 'ok');
      card.classList.add('flash');
      if (flashTimer) clearTimeout(flashTimer);
      flashTimer = setTimeout(function () { card.classList.remove('flash'); }, 900);
    } else {
      toast(t('common.copyFailed'), 'warn');
    }
  });
  card.appendChild(codeRow);

  const ft = el('div', 'totp-ft');
  ft.appendChild(el('span', 'totp-hint', t('board.totpCopyHint')));
  const codes = Array.isArray(item.recoveryCodes) ? item.recoveryCodes : [];
  if (codes.length) {
    const remaining = codes.filter(function (c) { return !c.used; }).length;
    ft.appendChild(button(t('board.recovery', { n: remaining }), 'copy-btn recovery-btn', function () {
      openRecoveryModal(item);
    }));
  }
  card.appendChild(ft);
  return card;
}

function tickTotp() {
  if (!state.token || !state.vault) return;
  const list = state.vault.totps || [];
  let needRefresh = false;
  list.forEach(function (item) {
    const current = Number(item.remainingSeconds);
    if (isFinite(current) && current > 0) item.remainingSeconds = current - 1;
    if (Number(item.remainingSeconds) <= 0) needRefresh = true;
  });
  for (let i = 0; i < state.totpRings.length; i++) updateRing(state.totpRings[i]);
  if (state.liveBanner && state.liveBanner.code) {
    const item = state.liveBanner.item;
    state.liveBanner.code.textContent = str(item.formatted) || formatCode(str(item.code));
  }
  if (needRefresh && list.length) refreshTotp();
}

/* ============ 4. 推送工作室 ============ */

const PUSH_SCHEMA = {
  prompt: {
    labelKey: 'push.kindPrompt',
    icon: 'prompts',
    fields: [
      { key: 'title', labelKey: 'push.fieldTitle', required: true, placeholderKey: 'push.phTitlePrompt' },
      { key: 'itemName', labelKey: 'push.fieldPromptName', placeholderKey: 'push.phPromptName' },
      { key: 'content', labelKey: 'push.fieldContent', required: true, multiline: true, placeholderKey: 'push.phContent' },
      { key: 'notes', labelKey: 'push.fieldNotes', multiline: true, placeholderKey: 'push.optional' }
    ]
  },
  ai: {
    labelKey: 'push.kindAi',
    icon: 'ai',
    fields: [
      { key: 'title', labelKey: 'push.fieldTitle', required: true, placeholderKey: 'push.phTitleAi' },
      { key: 'baseUrl', labelKey: 'push.fieldBaseUrl', required: true, placeholderKey: 'push.phBaseUrl' },
      { key: 'keyName', labelKey: 'push.fieldKeyName', placeholderKey: 'push.phKeyName' },
      { key: 'apiKey', labelKey: 'push.fieldApiKey', required: true, password: true, placeholderKey: 'push.phApiKey' },
      { key: 'models', labelKey: 'push.fieldModels', placeholderKey: 'push.phModels' },
      { key: 'notes', labelKey: 'push.fieldNotes', multiline: true, placeholderKey: 'push.optional' }
    ]
  },
  account: {
    labelKey: 'push.kindAccount',
    icon: 'accounts',
    fields: [
      { key: 'title', labelKey: 'push.fieldTitle', required: true, placeholderKey: 'push.phTitleAccount' },
      { key: 'username', labelKey: 'push.fieldUsername', placeholderKey: 'push.phUsername' },
      { key: 'password', labelKey: 'push.fieldPassword', password: true, generator: true, placeholderKey: 'push.phPassword' },
      { key: 'email', labelKey: 'push.fieldEmail', placeholderKey: 'push.optional' },
      { key: 'phone', labelKey: 'push.fieldPhone', placeholderKey: 'push.optional' },
      { key: 'websiteUrl', labelKey: 'push.fieldUrl', placeholderKey: 'push.phUrl' },
      { key: 'notes', labelKey: 'push.fieldNotes', multiline: true, placeholderKey: 'push.optional' }
    ]
  }
};

function renderPushSeg() {
  const seg = document.getElementById('push-seg');
  if (!seg) return;
  clearNode(seg);
  ['prompt', 'ai', 'account'].forEach(function (kind) {
    const def = PUSH_SCHEMA[kind];
    const b = el('button', 'seg-item' + (state.pushKind === kind ? ' active' : ''));
    b.type = 'button';
    b.setAttribute('role', 'tab');
    b.appendChild(svgIcon(def.icon, 12));
    b.appendChild(el('span', '', t(def.labelKey)));
    b.addEventListener('click', function () {
      if (state.pushKind === kind) return;
      state.pushKind = kind;
      renderPushStudio();
    });
    seg.appendChild(b);
  });
}

function renderPushStudio() {
  renderPushSeg();
  const root = document.getElementById('push-fields');
  if (!root) return;
  buildPushFields(root);
  renderPushLog();
  const submit = document.getElementById('push-submit');
  if (submit) {
    clearNode(submit);
    submit.appendChild(svgIcon('push', 13));
    submit.appendChild(el('span', '', t('push.submit')));
  }
}

function buildPushFields(root) {
  clearNode(root);
  root.setAttribute('data-kind', state.pushKind);
  const schema = PUSH_SCHEMA[state.pushKind] || PUSH_SCHEMA.prompt;
  schema.fields.forEach(function (field) {
    const row = el('div', 'field-row');
    const label = el('label', 'field-label', t(field.labelKey));
    if (field.required) label.appendChild(el('span', 'req', '*'));
    row.appendChild(label);

    let input;
    if (field.multiline) {
      input = el('textarea', 'input');
      input.rows = field.key === 'content' ? 8 : 3;
    } else {
      input = el('input', 'input');
      input.type = field.password ? 'password' : 'text';
      if (field.password) input.autocomplete = 'new-password';
    }
    input.setAttribute('data-key', field.key);
    if (field.placeholderKey) input.placeholder = t(field.placeholderKey);
    input.id = 'push-field-' + field.key;

    if (field.password) {
      const wrap = el('div', field.generator ? 'input-wrap has-gen' : 'input-wrap');
      wrap.appendChild(input);
      const eye = iconButton('eye', t('common.toggleSecret'), function () {
        input.type = input.type === 'password' ? 'text' : 'password';
        setIcon(eye, input.type === 'password' ? 'eye' : 'eye-off', 14);
      }, 'input-inline-btn', 14);
      wrap.appendChild(eye);
      if (field.generator) {
        const dice = iconButton('dice', t('push.genPassword'), function () {
          input.value = generatePassword(20);
          input.type = 'text';
          setIcon(eye, 'eye-off', 14);
          toast(t('push.genPasswordToast'), 'ok');
        }, 'input-inline-btn', 14);
        dice.style.right = '34px';
        wrap.appendChild(dice);
      }
      row.appendChild(wrap);
    } else {
      row.appendChild(input);
    }
    root.appendChild(row);

    input.addEventListener('keydown', function (event) {
      if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
        event.preventDefault();
        submitPush();
      }
    });
  });
}

function generatePassword(length) {
  const lower = 'abcdefghijkmnopqrstuvwxyz';
  const upper = 'ABCDEFGHJKLMNPQRSTUVWXYZ';
  const digits = '23456789';
  const symbols = '!@#*_-+=?';
  const all = lower + upper + digits + symbols;
  const bytes = new Uint32Array(length + 8);
  crypto.getRandomValues(bytes);
  let out = '';
  const pools = [lower, upper, digits, symbols];
  for (let i = 0; i < pools.length; i++) {
    out += pools[i].charAt(bytes[i] % pools[i].length);
  }
  for (let i = pools.length; i < length; i++) {
    out += all.charAt(bytes[i] % all.length);
  }
  const chars = out.split('');
  for (let i = chars.length - 1; i > 0; i--) {
    const j = bytes[length + (i % 8)] % (i + 1);
    const tmp = chars[i];
    chars[i] = chars[j];
    chars[j] = tmp;
  }
  return chars.join('');
}

function renderPushLog() {
  const root = document.getElementById('push-log-list');
  const count = document.getElementById('push-log-count');
  if (count) count.textContent = String(state.pushHistory.length);
  if (!root) return;
  clearNode(root);
  if (!state.pushHistory.length) {
    const empty = el('div', 'empty-state');
    empty.appendChild(svgIcon('inbox', 22));
    empty.appendChild(el('div', 'empty-title', t('push.logEmptyTitle')));
    empty.appendChild(el('div', 'empty-sub', t('push.logEmptySub')));
    root.appendChild(empty);
    return;
  }
  state.pushHistory.forEach(function (entry) {
    const row = el('div', 'push-log-row');
    const pill = el('span', 'pill accent');
    const def = PUSH_SCHEMA[entry.kind];
    pill.appendChild(svgIcon(def ? def.icon : 'inbox', 10));
    pill.appendChild(el('span', '', def ? t(def.labelKey) : t('type.item')));
    row.appendChild(pill);
    const main = el('div', 'push-log-main');
    main.appendChild(el('div', 'push-log-title', entry.title));
    main.appendChild(el('div', 'push-log-time', entry.time));
    row.appendChild(main);
    row.appendChild(iconSlot('check', 14, 'push-log-check'));
    root.appendChild(row);
  });
}

function setPushStatus(text, kind) {
  const node = document.getElementById('push-status');
  if (!node) return;
  node.textContent = text || '';
  node.className = 'push-status' + (kind ? ' ' + kind : '');
}

function collectPushPayload() {
  const root = document.getElementById('push-fields');
  const payload = { kind: state.pushKind };
  if (!root) return payload;
  const inputs = root.querySelectorAll('[data-key]');
  for (let i = 0; i < inputs.length; i++) {
    payload[inputs[i].getAttribute('data-key')] = inputs[i].value;
  }
  return payload;
}

function resetPushForm() {
  const root = document.getElementById('push-fields');
  if (!root) return;
  const inputs = root.querySelectorAll('[data-key]');
  for (let i = 0; i < inputs.length; i++) inputs[i].value = '';
  const first = root.querySelector('[data-key="title"]');
  if (first) first.focus();
  setPushStatus('', '');
}

async function submitPush() {
  const payload = collectPushPayload();
  const title = str(payload.title).trim();
  if (!title) {
    setPushStatus(t('push.needTitle'), 'error');
    return;
  }
  if (state.pushKind === 'prompt' && !str(payload.content).trim()) {
    setPushStatus(t('push.needContent'), 'error');
    return;
  }
  if (state.pushKind === 'ai' && (!str(payload.baseUrl).trim() || !str(payload.apiKey).trim())) {
    setPushStatus(t('push.needAi'), 'error');
    return;
  }
  if (state.pushKind === 'account' && !str(payload.username).trim() && !str(payload.password) && !str(payload.websiteUrl).trim()) {
    setPushStatus(t('push.needAccount'), 'error');
    return;
  }
  if (!state.allowPush) {
    setPushStatus(t('push.disabled'), 'error');
    return;
  }
  const submit = document.getElementById('push-submit');
  if (submit) submit.disabled = true;
  setPushStatus(t('push.sending'), '');

  const body = { kind: state.pushKind };
  const schema = PUSH_SCHEMA[state.pushKind];
  schema.fields.forEach(function (field) {
    const value = str(payload[field.key]).trim();
    if (value) body[field.key] = field.key === 'models' ? value : payload[field.key];
  });
  body.title = title;

  try {
    const result = await api('/api/push', body);
    if (result && result.ok) {
      const now = new Date();
      const time = [now.getHours(), now.getMinutes(), now.getSeconds()].map(function (n) {
        return n < 10 ? '0' + n : String(n);
      }).join(':');
      state.pushHistory.unshift({ kind: state.pushKind, title: title, time: time });
      setPushStatus(result.message || t('push.sent'), 'ok');
      toast(t('push.sentShort'), 'ok');
      resetPushForm();
      renderPushLog();
      await loadVault(true);
    } else {
      setPushStatus(result && result.message ? result.message : t('push.failed'), 'error');
    }
  } catch (e) {
    if (e && e.sessionEnded) return;
    setPushStatus(e && e.message ? e.message : t('push.failed'), 'error');
  } finally {
    if (submit) submit.disabled = false;
  }
}

/* ============ 5. 抽屉 ============ */

function openDrawer() {
  state.drawerOpen = true;
  const sidebar = document.getElementById('sidebar');
  const backdrop = document.getElementById('drawer-backdrop');
  if (sidebar) sidebar.classList.add('open');
  if (backdrop) backdrop.classList.remove('hidden');
}

function closeDrawer() {
  state.drawerOpen = false;
  const sidebar = document.getElementById('sidebar');
  const backdrop = document.getElementById('drawer-backdrop');
  if (sidebar) sidebar.classList.remove('open');
  if (backdrop) backdrop.classList.add('hidden');
}
