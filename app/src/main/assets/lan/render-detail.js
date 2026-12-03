'use strict';

/* ============================================================
 * BoxKey LAN · render-detail.js
 * ------------------------------------------------------------
 * 详情面板（账号 / AI 配置 / 提示词）+ 2FA 圆环 + 弹层内容。
 * 数据模型与 DOM 基元来自 ui-core.js，文案来自 i18n.js。
 * ============================================================ */

/* ============ 1. 密码强度 / 彩色明文 ============ */

function passwordStrength(pw) {
  const s = str(pw);
  if (!s) return null;
  let classes = 0;
  if (/[a-z]/.test(s)) classes += 1;
  if (/[A-Z]/.test(s)) classes += 1;
  if (/[0-9]/.test(s)) classes += 1;
  if (/[^A-Za-z0-9]/.test(s)) classes += 1;
  const unique = new Set(s.split('')).size;
  let score = 0;
  if (s.length >= 8) score += 1;
  if (s.length >= 12) score += 1;
  if (s.length >= 16) score += 1;
  if (s.length >= 20) score += 1;
  if (classes >= 2) score += 1;
  if (classes >= 3) score += 1;
  if (classes >= 4) score += 1;
  if (unique >= Math.min(s.length, 10)) score += 1;
  let level = 0;
  if (score >= 7) level = 3;
  else if (score >= 5) level = 2;
  else if (score >= 3) level = 1;
  if (s.length < 8) level = Math.min(level, 1);
  if (s.length < 6) level = 0;
  const labels = [t('strength.weak'), t('strength.medium'), t('strength.strong'), t('strength.excellent')];
  return { level: level, label: labels[level] };
}

function charKind(ch) {
  if (/[0-9]/.test(ch)) return 'pw-digit';
  if (/[A-Za-z]/.test(ch)) return 'pw-letter';
  return 'pw-symbol';
}

function paintPassword(target, password) {
  const text = str(password);
  let buffer = '';
  let kind = '';
  for (let i = 0; i <= text.length; i++) {
    const current = i < text.length ? charKind(text.charAt(i)) : '';
    if (i === text.length || (kind && current !== kind)) {
      target.appendChild(el('span', kind, buffer));
      buffer = '';
    }
    if (i < text.length) {
      kind = current;
      buffer += text.charAt(i);
    }
  }
}

/* ============ 3. 通用详情积木 ============ */

function detailCanvas() {
  return document.getElementById('detail-root');
}

function emptyDetail() {
  const wrap = el('div', 'detail-inner');
  const empty = el('div', 'empty-state');
  empty.style.paddingTop = '90px';
  empty.appendChild(svgIcon('key', 30));
  empty.appendChild(el('div', 'empty-title', t('detail.emptyTitle')));
  empty.appendChild(el('div', 'empty-sub', t('detail.emptySub')));
  wrap.appendChild(empty);
  return wrap;
}

function backBar() {
  const bar = el('button', 'detail-back');
  bar.type = 'button';
  bar.appendChild(svgIcon('back', 14));
  bar.appendChild(el('span', '', t('detail.back')));
  bar.addEventListener('click', function () {
    state.detailOpen = false;
    const pane = document.getElementById('master-view');
    if (pane) pane.classList.remove('detail-open');
  });
  return bar;
}

function heroHeader(opts) {
  const hero = el('div', 'hero');
  hero.appendChild(monogram(opts.title, opts.type, 52, true));
  const main = el('div', 'hero-main');
  main.appendChild(el('h1', 'hero-title', opts.title));
  const badges = el('div', 'hero-badges');
  if (opts.pinned) {
    const pin = el('span', 'pill warn');
    pin.appendChild(svgIcon('pinned', 10));
    pin.appendChild(el('span', '', t('detail.pinned')));
    badges.appendChild(pin);
  }
  (opts.badges || []).forEach(function (b) {
    badges.appendChild(b);
  });
  main.appendChild(badges);
  if (opts.tags && opts.tags.length) {
    const tags = el('div', 'tags-row');
    opts.tags.forEach(function (tag) {
      tags.appendChild(el('span', 'pill tag', '#' + str(tag)));
    });
    main.appendChild(tags);
  }
  hero.appendChild(main);
  const aside = el('div', 'hero-aside');
  (opts.actions || []).forEach(function (a) { aside.appendChild(a); });
  if (aside.childNodes.length) hero.appendChild(aside);
  return hero;
}

function makeStrengthPill(strength) {
  const pill = el('span', 'pill strength-' + strength.level);
  pill.style.marginLeft = '8px';
  pill.appendChild(el('span', '', strength.label));
  return pill;
}

function secretRow(opts) {
  const row = el('div', 'crow');
  const label = el('div', 'crow-label');
  if (opts.icon) label.appendChild(svgIcon(opts.icon, 12));
  label.appendChild(el('span', '', opts.label));
  row.appendChild(label);

  const value = el('div', 'crow-value' + (opts.dim ? ' dim' : ''));
  const actions = el('div', 'crow-actions');
  const key = opts.revealKey;
  const sensitive = !!opts.sensitive;

  function paint() {
    clearNode(value);
    const isOpen = !sensitive || state.revealed.has(key);
    if (!isOpen) {
      value.appendChild(el('span', 'pw-mask', '••••••••••••'));
      if (opts.strength) value.appendChild(makeStrengthPill(opts.strength));
      return;
    }
    if (opts.password) {
      const holder = el('span', 'secret-value');
      paintPassword(holder, opts.value);
      value.appendChild(holder);
    } else {
      value.textContent = str(opts.value) || '—';
    }
    if (opts.strength) value.appendChild(makeStrengthPill(opts.strength));
  }

  paint();

  if (sensitive) {
    const eye = iconButton('eye', t('common.toggleSecret'), function () {
      if (state.revealed.has(key)) state.revealed.delete(key);
      else state.revealed.add(key);
      paint();
      setIcon(eye, state.revealed.has(key) ? 'eye-off' : 'eye', 14);
      eye.title = state.revealed.has(key) ? t('common.hide') : t('common.show');
    }, '', 14);
    setIcon(eye, state.revealed.has(key) ? 'eye-off' : 'eye', 14);
    actions.appendChild(eye);
  }
  if (opts.largeType) {
    actions.appendChild(iconButton('type', t('detail.largeType'), function () {
      openLargeType(opts.title || t('detail.fieldPassword'), opts.value);
    }, '', 14));
  }
  if (opts.url) {
    const link = el('a', 'icon-btn');
    link.href = str(opts.value);
    link.target = '_blank';
    link.rel = 'noopener noreferrer';
    link.title = t('detail.openInBrowser');
    link.setAttribute('aria-label', t('detail.openInBrowser'));
    link.appendChild(svgIcon('external', 14));
    actions.appendChild(link);
  }
  actions.appendChild(copyBtn(opts.value, { size: 13, square: true, title: t('detail.copyLabel', { label: opts.label }) }));
  row.appendChild(value);
  row.appendChild(actions);
  return row;
}

/* ============ 4. 2FA 圆环 ============ */

const RING_RADIUS = 20;
const RING_CIRC = 2 * Math.PI * RING_RADIUS;

function totpRing(item, small) {
  const wrap = el('div', 'ring-wrap' + (small ? ' small' : ''));
  const svg = svgNode('svg', {
    width: small ? '38' : '48', height: small ? '38' : '48',
    viewBox: '0 0 48 48', 'aria-hidden': 'true', focusable: 'false'
  });
  const track = svgNode('circle', {
    cx: '24', cy: '24', r: String(RING_RADIUS),
    fill: 'none', stroke: 'var(--border-strong)', 'stroke-width': '3'
  });
  const path = svgNode('circle', {
    cx: '24', cy: '24', r: String(RING_RADIUS),
    fill: 'none', stroke: 'var(--ok)', 'stroke-width': '3',
    'stroke-linecap': 'round',
    'stroke-dasharray': RING_CIRC.toFixed(2),
    'stroke-dashoffset': '0'
  });
  svg.appendChild(track);
  svg.appendChild(path);
  wrap.appendChild(svg);
  const sec = el('div', 'ring-sec', '0');
  wrap.appendChild(sec);
  const view = { item: item, path: path, sec: sec, wrap: wrap };
  state.totpRings.push(view);
  updateRing(view);
  return wrap;
}

function updateRing(view) {
  const period = Number(view.item.period) > 0 ? Number(view.item.period) : 30;
  const remain = Math.max(0, Math.min(period, Number(view.item.remainingSeconds) || 0));
  const ratio = period > 0 ? remain / period : 0;
  view.path.setAttribute('stroke-dashoffset', (RING_CIRC * (1 - ratio)).toFixed(2));
  const color = remain <= 5 ? 'var(--danger)' : (remain <= 10 ? 'var(--warn)' : 'var(--ok)');
  view.path.setAttribute('stroke', color);
  view.sec.textContent = String(remain);
  view.wrap.classList.toggle('is-danger', remain <= 5);
}

function formatCode(code) {
  const s = str(code).replace(/\s+/g, '');
  if (s.length === 6) return s.slice(0, 3) + ' ' + s.slice(3);
  if (s.length === 8) return s.slice(0, 4) + ' ' + s.slice(4);
  return s;
}

/* ============ 5. 联动 2FA ============ */

function accountTotpMatch(item) {
  const list = (state.vault && state.vault.totps) || [];
  if (!list.length) return null;
  const targets = [];
  const host = normText(hostOf(item.websiteUrl));
  targets.push(normText(item.title));
  if (host) targets.push(host);
  const ids = [str(item.username), str(item.email)].filter(Boolean).map(normText).filter(Boolean);
  let best = null;
  for (let i = 0; i < list.length; i++) {
    const t2 = list[i] || {};
    const issuer = normText(t2.issuer);
    const account = normText(t2.account);
    let score = 0;
    for (let j = 0; j < targets.length; j++) {
      const target = targets[j];
      if (!target || target.length < 2) continue;
      if (issuer && (issuer === target || issuer.indexOf(target) >= 0 || target.indexOf(issuer) >= 0)) score += 2;
      if (host && issuer && host.indexOf(issuer) >= 0) score += 1;
    }
    for (let k = 0; k < ids.length; k++) {
      if (account && account === ids[k]) score += 3;
      else if (account && ids[k] && (account.indexOf(ids[k]) >= 0 || ids[k].indexOf(account) >= 0)) score += 1;
    }
    if (score > 0 && (!best || score > best.score)) best = { item: t2, score: score };
  }
  return best ? best.item : null;
}

function matchedTotpBanner(item) {
  const match = accountTotpMatch(item);
  if (!match) return null;
  const banner = el('div', 'tfa-banner');
  const main = el('div', 'tfa-banner-main');
  const label = el('div', 'tfa-banner-label');
  label.appendChild(el('span', 'dot-live'));
  label.appendChild(el('span', '', t('totp.matched')));
  main.appendChild(label);
  main.appendChild(el('div', 'tfa-banner-issuer', str(match.issuer) + (match.account ? ' · ' + str(match.account) : '')));
  banner.appendChild(main);

  const code = el('div', 'tfa-code', str(match.formatted) || formatCode(str(match.code)));
  banner.appendChild(code);
  banner.appendChild(totpRing(match, true));

  const actions = el('div', 'tfa-actions');
  actions.appendChild(copyBtn(function () { return str(match.code); }, { label: t('totp.copy'), size: 12 }));
  banner.appendChild(actions);

  state.liveBanner = { item: match, code: code };
  return banner;
}

/* ============ 6. 详情 —— 账号 ============ */

function renderAccountDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());

  const password = str(item.password);
  const username = str(item.username);
  const email = str(item.email);

  const host = hostOf(item.websiteUrl);
  const badges = [];
  if (host) {
    if (isHttpUrl(item.websiteUrl)) {
      const link = el('a', 'host-link');
      link.href = str(item.websiteUrl);
      link.target = '_blank';
      link.rel = 'noopener noreferrer';
      link.appendChild(svgIcon('globe', 11));
      link.appendChild(el('span', 'host-text', host));
      badges.push(link);
    } else {
      const badge = el('span', 'pill');
      badge.appendChild(svgIcon('globe', 11));
      badge.appendChild(el('span', 'host-text', host));
      badges.push(badge);
    }
  }
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }

  wrap.appendChild(heroHeader({
    title: str(item.title) || t('detail.unnamedAccount'),
    type: 'account',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (password) {
    const primary = button('', 'btn btn-primary');
    primary.appendChild(svgIcon('key', 13));
    primary.appendChild(el('span', '', t('detail.copyPassword')));
    primary.appendChild(el('span', 'keycap', 'C'));
    primary.addEventListener('click', function () { copyText(password); });
    strip.appendChild(primary);
  }
  if (username) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('accounts', 13));
    b.appendChild(el('span', '', t('detail.copyUsername')));
    b.addEventListener('click', function () { copyText(username); });
    strip.appendChild(b);
  }
  if (email && email !== username) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('mail', 13));
    b.appendChild(el('span', '', t('detail.copyEmail')));
    b.addEventListener('click', function () { copyText(email); });
    strip.appendChild(b);
  }
  if (password) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('type', 13));
    b.appendChild(el('span', '', t('detail.largeTypePassword')));
    b.addEventListener('click', function () { openLargeType(str(item.title) || t('detail.fieldPassword'), password); });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  const banner = matchedTotpBanner(item);
  if (banner) wrap.appendChild(banner);

  const card = el('div', 'card');
  const hd = el('div', 'card-hd');
  hd.appendChild(svgIcon('lock', 13));
  hd.appendChild(el('span', '', t('detail.credentials')));
  card.appendChild(hd);

  if (username) {
    card.appendChild(secretRow({ label: t('detail.fieldUsername'), icon: 'accounts', value: username, title: t('detail.fieldUsername') }));
  }
  if (password) {
    card.appendChild(secretRow({
      label: t('detail.fieldPassword'), icon: 'key', value: password, sensitive: true, password: true,
      revealKey: 'pw:' + entry.id, strength: passwordStrength(password),
      title: t('detail.fieldPassword'), largeType: true
    }));
  }
  if (email) {
    card.appendChild(secretRow({ label: t('detail.fieldEmail'), icon: 'mail', value: email, title: t('detail.fieldEmail') }));
  }
  if (str(item.phone)) {
    card.appendChild(secretRow({ label: t('detail.fieldPhone'), icon: 'phone', value: str(item.phone), title: t('detail.fieldPhone') }));
  }
  if (str(item.websiteUrl)) {
    card.appendChild(secretRow({
      label: t('detail.fieldUrl'), icon: 'globe', value: str(item.websiteUrl), dim: true,
      url: isHttpUrl(item.websiteUrl), title: t('detail.fieldUrl')
    }));
  }
  if (card.querySelector('.crow')) wrap.appendChild(card);

  const fields = Array.isArray(item.customFields) ? item.customFields : [];
  if (fields.length) {
    const fc = el('div', 'card');
    const fhd = el('div', 'card-hd');
    fhd.appendChild(svgIcon('list', 13));
    fhd.appendChild(el('span', '', t('detail.customFields')));
    fhd.appendChild(el('span', 'spacer'));
    fhd.appendChild(el('span', 'count', String(fields.length)));
    fc.appendChild(fhd);
    fields.forEach(function (field, index) {
      const name = str(field.name) || t('detail.field');
      const value = str(field.value);
      fc.appendChild(secretRow({
        label: name,
        icon: 'hash',
        value: value,
        sensitive: !!field.sensitive,
        revealKey: 'field:' + entry.id + ':' + index,
        url: isHttpUrl(value),
        dim: !field.sensitive,
        title: name
      }));
    });
    wrap.appendChild(fc);
  }

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);

  return wrap;
}

/* ============ 7. 备注 / 逐行复制 ============ */

function notesSection(entry, notes) {
  const text = str(notes);
  if (!text.trim()) return null;
  const card = el('div', 'card');
  const hd = el('div', 'card-hd');
  hd.appendChild(svgIcon('list', 13));
  hd.appendChild(el('span', '', t('detail.notes')));

  const lines = text.split('\n').map(function (line) { return line.trim(); }).filter(Boolean);
  const autoLine = lines.length >= 3 && lines.every(function (line) { return line.length <= 60; });
  const modeKey = 'notes:' + entry.id;
  const enabled = state.notesMode[modeKey] === undefined ? autoLine : !!state.notesMode[modeKey];

  hd.appendChild(el('span', 'spacer'));
  const toggle = el('button', 'pill-toggle' + (enabled ? ' on' : ''));
  toggle.type = 'button';
  toggle.appendChild(svgIcon('list', 10));
  toggle.appendChild(el('span', '', t('detail.notesLine')));
  hd.appendChild(toggle);
  hd.appendChild(copyBtn(text, { label: t('detail.notesCopyAll'), size: 11 }));
  card.appendChild(hd);

  const body = el('div');
  let lineMode = enabled;

  function paint() {
    clearNode(body);
    if (lineMode && lines.length) {
      lines.forEach(function (line, index) {
        const row = el('button', 'note-line');
        row.type = 'button';
        row.title = t('detail.notesCopyLine');
        row.appendChild(el('span', 'nl-idx', String(index + 1)));
        row.appendChild(el('span', 'nl-text', line));
        const icon = el('span', 'nl-copy');
        icon.appendChild(svgIcon('copy', 12));
        row.appendChild(icon);
        row.addEventListener('click', function () { copyText(line); });
        body.appendChild(row);
      });
    } else {
      body.appendChild(el('pre', 'notes-pre', text));
    }
    toggle.classList.toggle('on', lineMode);
  }

  toggle.addEventListener('click', function () {
    lineMode = !lineMode;
    state.notesMode[modeKey] = lineMode;
    paint();
  });

  paint();
  card.appendChild(body);
  return card;
}

/* ============ 8. 详情 —— AI 配置 ============ */

function aiState(entry) {
  const item = entry.item;
  const keys = Array.isArray(item.keys) ? item.keys : [];
  let keyIndex = state.aiKey[entry.id];
  if (!isFinite(keyIndex) || keyIndex < 0 || keyIndex >= keys.length) keyIndex = 0;
  state.aiKey[entry.id] = keyIndex;
  const activeKey = keys[keyIndex] || {};
  const models = Array.isArray(activeKey.models) ? activeKey.models.map(str).filter(Boolean) : [];
  let model = state.aiModel[entry.id];
  if (model === undefined) model = models.length ? models[0] : '';
  let tab = state.aiSnippet[entry.id] || 'env';
  if (tab !== 'env' && tab !== 'export' && tab !== 'curl') tab = 'env';
  return { keys: keys, keyIndex: keyIndex, key: activeKey, models: models, model: model, tab: tab };
}

function snippetFor(key, tab, models, model) {
  const source = tab === 'export' ? key.exportSnippet : (tab === 'curl' ? key.curlSnippet : key.envSnippet);
  let text = str(source);
  if (!text) text = t('ai.noSnippet', { tab: tab === 'env' ? '.env' : tab });
  if (model) {
    models.forEach(function (m) {
      if (m && m !== model) text = text.split(m).join(model);
    });
  }
  return text;
}

function renderAiDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());
  const info = aiState(entry);
  const key = info.key;

  const badges = [];
  const platform = str(item.platform) || 'OpenAI';
  const platformPill = el('span', 'pill accent');
  platformPill.appendChild(svgIcon('ai', 11));
  platformPill.appendChild(el('span', '', platform));
  badges.push(platformPill);
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }
  wrap.appendChild(heroHeader({
    title: str(item.title) || t('ai.unnamed'),
    type: 'ai',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (str(item.baseUrl)) {
    const b = button('', 'btn btn-ghost');
    b.appendChild(svgIcon('server', 13));
    b.appendChild(el('span', '', t('ai.copyBaseUrl')));
    b.addEventListener('click', function () { copyText(str(item.baseUrl)); });
    strip.appendChild(b);
  }
  if (str(key.apiKey)) {
    const b = button('', 'btn btn-primary');
    b.appendChild(svgIcon('key', 13));
    b.appendChild(el('span', '', t('ai.copyApiKey')));
    b.addEventListener('click', function () { copyText(str(key.apiKey)); });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  if (str(item.baseUrl)) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('server', 13));
    hd.appendChild(el('span', '', t('ai.endpoint')));
    card.appendChild(hd);
    card.appendChild(secretRow({
      label: t('detail.fieldBaseUrl'), icon: 'globe', value: str(item.baseUrl), dim: true,
      url: isHttpUrl(item.baseUrl), title: t('detail.fieldBaseUrl')
    }));
    wrap.appendChild(card);
  }

  const keyCard = el('div', 'card');
  const khd = el('div', 'card-hd');
  khd.appendChild(svgIcon('key', 13));
  khd.appendChild(el('span', '', info.keys.length > 1 ? t('ai.keysCount', { n: info.keys.length }) : t('ai.keys')));
  keyCard.appendChild(khd);

  if (info.keys.length > 1) {
    const tabs = el('div', 'key-tabs');
    info.keys.forEach(function (k, index) {
      const tab = el('button', 'key-tab' + (index === info.keyIndex ? ' active' : ''));
      tab.type = 'button';
      tab.appendChild(svgIcon('key', 11));
      tab.appendChild(el('span', 'key-tab-name', str(k.name) || t('ai.keyFallback', { n: index + 1 })));
      tab.addEventListener('click', function () {
        state.aiKey[entry.id] = index;
        state.aiModel[entry.id] = undefined;
        renderDetail();
      });
      tabs.appendChild(tab);
    });
    keyCard.appendChild(tabs);
  }

  const apiKey = str(key.apiKey);
  keyCard.appendChild(secretRow({
    label: str(key.name) || t('detail.fieldApiKey'),
    icon: 'key',
    value: apiKey,
    sensitive: true,
    revealKey: 'ai:' + entry.id + ':' + info.keyIndex,
    title: t('detail.fieldApiKey')
  }));

  if (info.models.length) {
    const pills = el('div', 'model-pills');
    info.models.forEach(function (model) {
      const pill = el('button', 'model-pill' + (model === info.model ? ' active' : ''));
      pill.type = 'button';
      pill.textContent = model;
      pill.title = t('ai.modelPillTitle');
      pill.addEventListener('click', function () {
        state.aiModel[entry.id] = model;
        renderDetail();
      });
      pill.addEventListener('dblclick', function () { copyText(model); });
      pills.appendChild(pill);
    });
    keyCard.appendChild(pills);
    keyCard.appendChild(el('div', 'model-hint', t('ai.modelHint')));
  }

  const studioTabs = [
    { id: 'env', label: '.env' },
    { id: 'export', label: 'export' },
    { id: 'curl', label: 'cURL' }
  ];
  const hasSnippets = str(key.envSnippet) || str(key.exportSnippet) || str(key.curlSnippet);
  if (hasSnippets) {
    const studio = el('div', 'studio');
    const bar = el('div', 'studio-bar');
    const seg = el('div', 'seg');
    studioTabs.forEach(function (t2) {
      const b = el('button', 'seg-item' + (info.tab === t2.id ? ' active' : ''), t2.label);
      b.type = 'button';
      b.addEventListener('click', function () {
        state.aiSnippet[entry.id] = t2.id;
        renderDetail();
      });
      seg.appendChild(b);
    });
    bar.appendChild(seg);
    bar.appendChild(el('span', 'spacer'));
    bar.appendChild(copyBtn(function () {
      const current = aiState(entry);
      return snippetFor(current.key, current.tab, current.models, current.model);
    }, { label: t('ai.copySnippet'), size: 11 }));
    studio.appendChild(bar);
    studio.appendChild(el('pre', 'term', snippetFor(key, info.tab, info.models, info.model)));
    keyCard.appendChild(studio);
  }

  wrap.appendChild(keyCard);

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);
  return wrap;
}

/* ============ 9. 详情 —— 提示词 ============ */

const VAR_PATTERN = /\{\{\s*([^{}]+?)\s*\}\}/g;

function collectVars(item) {
  const items = Array.isArray(item.items) ? item.items : [];
  const found = [];
  items.forEach(function (entry) {
    const content = str(entry.content);
    let match;
    VAR_PATTERN.lastIndex = 0;
    while ((match = VAR_PATTERN.exec(content)) !== null) {
      const name = varKey(match[1]);
      if (name && found.indexOf(name) < 0) found.push(name);
    }
  });
  return found;
}

function varKey(raw) {
  return str(raw).trim();
}

function substituteVars(content, values) {
  return str(content).replace(VAR_PATTERN, function (whole, name) {
    const key = varKey(name);
    const value = values[key];
    return value ? value : whole;
  });
}

function renderPromptDetail(entry) {
  const item = entry.item;
  const wrap = el('div', 'detail-inner');
  wrap.appendChild(backBar());
  const items = Array.isArray(item.items) ? item.items : [];
  const fields = Array.isArray(item.fields) ? item.fields : [];
  let total = 0;
  items.forEach(function (it) { total += charCount(it.content); });

  const badges = [];
  if (str(item.type)) badges.push(el('span', 'pill accent', str(item.type)));
  if (str(item.groupName)) {
    const g = el('span', 'pill group');
    g.appendChild(svgIcon('folder', 11));
    g.appendChild(el('span', '', str(item.groupName)));
    badges.push(g);
  }
  badges.push(el('span', 'pill', t('prompt.chars', { n: total })));

  wrap.appendChild(heroHeader({
    title: str(item.title) || t('prompt.unnamed'),
    type: 'prompt',
    pinned: item.pinned === true,
    badges: badges,
    tags: Array.isArray(item.tags) ? item.tags : []
  }));

  const strip = el('div', 'action-strip');
  if (items.length) {
    const b = button('', 'btn btn-primary');
    b.appendChild(svgIcon('copy', 13));
    b.appendChild(el('span', '', t('prompt.copyBody')));
    b.addEventListener('click', function () {
      copyText(substituteVars(items[0].content, state.varValues[entry.id] || {}));
    });
    strip.appendChild(b);
  }
  if (strip.childNodes.length) wrap.appendChild(strip);

  const vars = collectVars(item);
  if (vars.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('code', 13));
    hd.appendChild(el('span', '', t('prompt.vars')));
    hd.appendChild(el('span', 'spacer'));
    hd.appendChild(el('span', 'count', t('prompt.varsCount', { n: vars.length })));
    card.appendChild(hd);

    const values = state.varValues[entry.id] || {};
    const grid = el('div', 'var-grid');
    vars.forEach(function (name) {
      const field = el('div', 'var-field');
      const label = el('div', 'var-label', '{{' + name + '}}');
      field.appendChild(label);
      const input = el('input', 'input');
      input.type = 'text';
      input.placeholder = t('prompt.fillVar', { name: name });
      input.value = values[name] || '';
      input.addEventListener('input', function () {
        const bag = state.varValues[entry.id] || {};
        bag[name] = input.value;
        state.varValues[entry.id] = bag;
        preview.textContent = substituteVars(items.length ? items[0].content : '', bag);
      });
      field.appendChild(input);
      grid.appendChild(field);
    });
    card.appendChild(grid);

    const previewWrap = el('div', 'var-preview');
    const ph = el('div', 'var-preview-hd');
    ph.appendChild(svgIcon('eye', 11));
    ph.appendChild(el('span', '', t('prompt.preview')));
    ph.appendChild(el('span', 'spacer'));
    ph.appendChild(button(t('prompt.copyFilled'), 'copy-btn', function () {
      copyText(substituteVars(items.length ? items[0].content : '', state.varValues[entry.id] || {}));
    }));
    previewWrap.appendChild(ph);
    const preview = el('pre', '', substituteVars(items.length ? items[0].content : '', values));
    previewWrap.appendChild(preview);
    card.appendChild(previewWrap);
    wrap.appendChild(card);
  }

  if (items.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('prompts', 13));
    hd.appendChild(el('span', '', t('prompt.body')));
    hd.appendChild(el('span', 'spacer'));
    hd.appendChild(el('span', 'count', t('prompt.sections', { n: items.length })));
    card.appendChild(hd);

    items.forEach(function (promptItem) {
      const row = el('div', 'prompt-item');
      const head = el('div', 'prompt-item-hd');
      head.appendChild(el('span', 'prompt-item-name', str(promptItem.name) || t('prompt.itemName')));
      head.appendChild(el('span', 'prompt-item-count', t('prompt.chars', { n: charCount(promptItem.content) })));
      head.appendChild(copyBtn(function () {
        return substituteVars(promptItem.content, state.varValues[entry.id] || {});
      }, { label: t('prompt.copyBody'), size: 11 }));
      row.appendChild(head);
      row.appendChild(el('pre', 'prompt-body', str(promptItem.content)));
      card.appendChild(row);
    });
    wrap.appendChild(card);
  }

  if (fields.length) {
    const card = el('div', 'card');
    const hd = el('div', 'card-hd');
    hd.appendChild(svgIcon('list', 13));
    hd.appendChild(el('span', '', t('prompt.extraFields')));
    card.appendChild(hd);
    fields.forEach(function (field, index) {
      const value = str(field.value);
      card.appendChild(secretRow({
        label: str(field.name) || t('detail.field'),
        icon: 'hash',
        value: value,
        sensitive: !!field.sensitive,
        revealKey: 'pfield:' + entry.id + ':' + index,
        url: isHttpUrl(value),
        dim: true,
        title: str(field.name) || t('detail.field')
      }));
    });
    wrap.appendChild(card);
  }

  const notesCard = notesSection(entry, str(item.notes));
  if (notesCard) wrap.appendChild(notesCard);
  return wrap;
}

/* ============ 10. 详情分发 ============ */

function renderDetail() {
  const root = detailCanvas();
  if (!root) return;
  if (state.nav === 'totp' || state.nav === 'push') return;
  state.totpRings = [];
  state.liveBanner = null;
  clearNode(root);

  if (!state.detailOpen && window.innerWidth < 768) {
    return;
  }
  const entry = state.selectedId ? findEntry(state.selectedId) : null;
  if (!entry) {
    root.appendChild(emptyDetail());
    return;
  }
  let node;
  if (entry.type === 'account') node = renderAccountDetail(entry);
  else if (entry.type === 'ai') node = renderAiDetail(entry);
  else if (entry.type === 'prompt') node = renderPromptDetail(entry);
  else node = emptyDetail();
  root.appendChild(node);
}

/* ============ 11. 弹层内容 ============ */

function openLargeType(title, password) {
  const text = str(password);
  const body = el('div');
  const grid = el('div', 'lt-grid');
  for (let i = 0; i < text.length; i++) {
    const ch = text.charAt(i);
    if (ch === ' ') {
      grid.appendChild(el('div', 'lt-space'));
      continue;
    }
    const tile = el('div', 'lt-tile');
    tile.appendChild(el('span', charKind(ch), ch));
    tile.appendChild(el('span', 'lt-idx', String(i + 1)));
    grid.appendChild(tile);
  }
  body.appendChild(grid);
  body.appendChild(el('div', 'lt-note', t('detail.largeTypeNote')));

  openModal({
    name: 'largeType',
    title: t('detail.largeTypeTitle', { title: title }),
    icon: 'type',
    wide: true,
    body: body,
    footer: [copyBtn(function () { return text; }, { label: t('detail.copyPassword'), size: 12 })]
  });
}

function openRecoveryModal(item) {
  const codes = Array.isArray(item.recoveryCodes) ? item.recoveryCodes : [];
  const body = el('div');
  const list = el('div', 'rec-list');
  let revealed = false;
  const render = function () {
    clearNode(list);
    if (!codes.length) {
      list.appendChild(el('div', 'rec-row', t('modal.noRecovery')));
      return;
    }
    codes.forEach(function (code, index) {
      const row = el('div', 'rec-row' + (code.used ? ' used' : ''));
      row.appendChild(el('span', 'rec-idx', String(index + 1)));
      const value = el('span', 'rec-code');
      value.textContent = revealed ? str(code.code) : '••••••••';
      if (!revealed) value.classList.add('rec-mask');
      row.appendChild(value);
      row.appendChild(copyBtn(str(code.code), {
        square: true, size: 12, title: t('modal.copyRecovery', { n: index + 1 })
      }));
      list.appendChild(row);
    });
  };
  render();
  body.appendChild(list);
  const toggle = button(t('modal.showRecovery'), 'btn btn-ghost btn-sm', function () {
    revealed = !revealed;
    toggle.textContent = revealed ? t('modal.hideRecovery') : t('modal.showRecovery');
    render();
  });
  const used = codes.filter(function (c) { return c.used; }).length;
  body.appendChild(el('div', 'lt-note', t('modal.recoveryNote', { total: codes.length, used: used })));

  openModal({
    name: 'recovery',
    title: t('modal.recoveryTitle', { issuer: str(item.issuer) || '2FA' }),
    icon: 'shield',
    wide: true,
    body: body,
    footer: [toggle]
  });
}

function openShortcutsModal() {
  const body = el('div');
  const table = el('table', 'sc-table');
  const rows = [
    { keys: ['/'], alt: ['Ctrl', 'K'], desc: t('sc.focusSearch') },
    { keys: ['↑', '↓'], desc: t('sc.move') },
    { keys: ['C'], desc: t('sc.copyPrimary') },
    { keys: ['H'], desc: t('sc.hideAll') },
    { keys: ['R'], desc: t('sc.refresh') },
    { keys: ['?'], desc: t('sc.shortcuts') },
    { keys: ['Esc'], desc: t('sc.escape') }
  ];
  rows.forEach(function (row) {
    const tr = el('tr');
    const keyCell = el('td');
    const keys = el('div', 'sc-keys');
    const list = row.alt || row.keys;
    list.forEach(function (key, index) {
      if (index > 0) keys.appendChild(el('span', '', row.alt && index === 1 ? t('sc.or') : ''));
      keys.appendChild(el('span', 'kbd', key));
    });
    keyCell.appendChild(keys);
    tr.appendChild(keyCell);
    const descCell = el('td');
    descCell.appendChild(el('span', '', row.desc));
    const right = el('td');
    right.appendChild(el('span', '', ''));
    tr.appendChild(descCell);
    tr.appendChild(right);
    table.appendChild(tr);
  });
  body.appendChild(table);
  openModal({
    name: 'shortcuts',
    title: t('modal.shortcuts'),
    icon: 'keyboard',
    narrow: true,
    body: body,
    footer: []
  });
}
