'use strict';

/* ============================================================
 * BoxKey LAN · ui-core.js
 * ------------------------------------------------------------
 * 会话状态 + 数据模型（导航 / 检索 / 排序）+ 内联 SVG 图标 +
 * DOM 基元 + 剪贴板 + 主题 + 弹层 + 语言按钮绑定。
 *
 * 全文件只用 textContent / createElement 构建节点，零 HTML 字符串拼接；
 * 图标为内联 SVG（Lucide 风格，零 CDN）。
 * ============================================================ */

/* ============ 1. 会话状态 ============ */

const state = {
  keys: null,
  token: null,
  vault: null,
  fingerprint: '',
  allowPush: false,
  nav: 'all',
  group: null,
  query: '',
  sort: 'default',
  selectedId: null,
  visible: [],
  detailOpen: false,
  drawerOpen: false,
  revealed: new Set(),
  aiKey: {},
  aiModel: {},
  aiSnippet: {},
  varValues: {},
  notesMode: {},
  totpQuery: '',
  totpBusy: false,
  totpRetryAt: 0,
  pushKind: 'prompt',
  pushHistory: [],
  pairing: false,
  sasPoll: 0,
  sasBusy: false,
  sessionEndsAt: 0,
  toastTimer: 0,
  modal: null,
  totpRings: [],
  liveBanner: null,
  lastFocus: null
};

/* ============ 2. 数据模型 ============ */

const NAV_DEFS = [
  { id: 'all', labelKey: 'nav.all', icon: 'all' },
  { id: 'accounts', labelKey: 'nav.accounts', icon: 'accounts' },
  { id: 'ai', labelKey: 'nav.ai', icon: 'ai' },
  { id: 'prompts', labelKey: 'nav.prompts', icon: 'prompts' },
  { id: 'totp', labelKey: 'nav.totp', icon: 'totp', live: true },
  { sep: true },
  { id: 'pinned', labelKey: 'nav.pinned', icon: 'pinned' },
  { id: 'push', labelKey: 'nav.push', icon: 'push', pushOnly: true }
];

function navLabel(nav) {
  for (let i = 0; i < NAV_DEFS.length; i++) {
    if (NAV_DEFS[i].id === nav) return t(NAV_DEFS[i].labelKey);
  }
  return t('nav.all');
}

function allEntries() {
  const v = state.vault;
  if (!v) return [];
  const out = [];
  const groups = [
    { type: 'account', list: v.accounts },
    { type: 'ai', list: v.aiConfigs },
    { type: 'prompt', list: v.prompts },
    { type: 'totp', list: v.totps }
  ];
  for (let g = 0; g < groups.length; g++) {
    const list = Array.isArray(groups[g].list) ? groups[g].list : [];
    for (let i = 0; i < list.length; i++) {
      const item = list[i] || {};
      out.push({
        type: groups[g].type,
        item: item,
        id: groups[g].type + ':' + str(item.id || ('i' + i)),
        order: i
      });
    }
  }
  return out;
}

function entriesForNav(nav) {
  const all = allEntries();
  if (nav === 'accounts') return all.filter(function (e) { return e.type === 'account'; });
  if (nav === 'ai') return all.filter(function (e) { return e.type === 'ai'; });
  if (nav === 'prompts') return all.filter(function (e) { return e.type === 'prompt'; });
  if (nav === 'pinned') return all.filter(function (e) { return e.item.pinned === true; });
  if (nav === 'totp') return all.filter(function (e) { return e.type === 'totp'; });
  return all;
}

function hasPinned() {
  return allEntries().some(function (e) { return e.item.pinned === true; });
}

function totalCount() {
  return allEntries().length;
}

function countFor(nav) {
  if (nav === 'pinned') return entriesForNav('pinned').length;
  if (nav === 'push') return 0;
  return entriesForNav(nav).length;
}

function titleOf(e) {
  const item = e.item || {};
  if (e.type === 'totp') return str(item.issuer) || str(item.account) || t('type.totpUnnamed');
  return str(item.title) || typeLabel(e.type);
}

function subtitleOf(e) {
  const item = e.item || {};
  if (e.type === 'account') {
    return str(item.username) || str(item.email) || hostOf(item.websiteUrl) || t('type.account');
  }
  if (e.type === 'ai') {
    const keys = Array.isArray(item.keys) ? item.keys : [];
    return (str(item.platform) || 'AI') + ' · ' + t('type.aiKeyCount', { n: keys.length });
  }
  if (e.type === 'prompt') {
    const items = Array.isArray(item.items) ? item.items : [];
    const preview = items.length ? firstLine(items[0].content, 34) : '';
    return t('type.promptSegments', { n: items.length }) + (preview ? ' · ' + preview : '');
  }
  return str(item.account) || t('type.totpCode');
}

function primarySecret(e) {
  const item = e.item || {};
  if (e.type === 'account') return str(item.password) || str(item.username);
  if (e.type === 'ai') {
    const keys = Array.isArray(item.keys) ? item.keys : [];
    return keys.length ? str(keys[0].apiKey) : '';
  }
  if (e.type === 'prompt') {
    const items = Array.isArray(item.items) ? item.items : [];
    return items.length ? str(items[0].content) : '';
  }
  return str(item.code);
}

function searchPartsOf(e) {
  const item = e.item || {};
  const parts = [item.title, item.groupName, item.notes];
  if (Array.isArray(item.tags)) {
    for (let i = 0; i < item.tags.length; i++) parts.push(item.tags[i]);
  }
  if (e.type === 'account') {
    parts.push(item.username, item.email, item.phone, item.websiteUrl, item.password);
    const fields = Array.isArray(item.customFields) ? item.customFields : [];
    for (let i = 0; i < fields.length; i++) parts.push(fields[i].name, fields[i].value);
  } else if (e.type === 'ai') {
    parts.push(item.baseUrl, item.platform);
    const keys = Array.isArray(item.keys) ? item.keys : [];
    for (let i = 0; i < keys.length; i++) {
      parts.push(keys[i].name, keys[i].apiKey);
      if (Array.isArray(keys[i].models)) {
        for (let m = 0; m < keys[i].models.length; m++) parts.push(keys[i].models[m]);
      }
    }
  } else if (e.type === 'prompt') {
    parts.push(item.type);
    const items = Array.isArray(item.items) ? item.items : [];
    for (let i = 0; i < items.length; i++) parts.push(items[i].name, items[i].content);
    const fields = Array.isArray(item.fields) ? item.fields : [];
    for (let i = 0; i < fields.length; i++) parts.push(fields[i].name, fields[i].value);
  } else {
    parts.push(item.issuer, item.account);
  }
  return parts;
}

function pinnedFirst(a, b) {
  const pa = a.item.pinned === true ? 0 : 1;
  const pb = b.item.pinned === true ? 0 : 1;
  if (pa !== pb) return pa - pb;
  return a.order - b.order;
}

function timeOf(value) {
  const n = Number(value);
  if (isFinite(n) && n > 0) return n;
  const parsed = Date.parse(str(value));
  return isFinite(parsed) ? parsed : 0;
}

function sortEntries(list, mode) {
  const out = list.slice();
  if (mode === 'name') {
    out.sort(function (a, b) {
      return titleOf(a).localeCompare(titleOf(b), 'zh-Hans-CN') || (a.order - b.order);
    });
    return out;
  }
  if (mode === 'recent') {
    out.sort(function (a, b) {
      const la = timeOf(a.item.lastUsedAt) || timeOf(a.item.updatedAt);
      const lb = timeOf(b.item.lastUsedAt) || timeOf(b.item.updatedAt);
      if (la !== lb) return lb - la;
      return pinnedFirst(a, b);
    });
    return out;
  }
  out.sort(pinnedFirst);
  return out;
}

function visibleEntries() {
  const scope = entriesForNav(state.nav);
  const query = state.query.trim();
  let list = scope.filter(function (e) {
    if (!matches(query, searchPartsOf(e))) return false;
    if (state.group) {
      const g = str(e.item.groupName) || t('side.ungrouped');
      if (g !== state.group) return false;
    }
    return true;
  });
  list = sortEntries(list, state.sort);
  return list;
}

function groupsOfScope() {
  const scope = entriesForNav(state.nav);
  const query = state.query.trim();
  const seen = [];
  scope.forEach(function (e) {
    if (!matches(query, searchPartsOf(e))) return;
    const g = str(e.item.groupName);
    if (g && seen.indexOf(g) < 0) seen.push(g);
  });
  seen.sort(function (a, b) { return a.localeCompare(b, 'zh-Hans-CN'); });
  return seen;
}

function findEntry(id) {
  const list = allEntries();
  for (let i = 0; i < list.length; i++) {
    if (list[i].id === id) return list[i];
  }
  return null;
}

/* ============ 3. 内联 SVG 图标 ============ */

const SVG_NS = 'http://www.w3.org/2000/svg';

const ICONS = {
  all: ['M12 2.6 3 7.2l9 4.6 9-4.6-9-4.6Z', 'm3 12.2 9 4.6 9-4.6', 'm3 17 9 4.6 9-4.6'],
  accounts: ['M19.5 20.5v-1.3a5.2 5.2 0 0 0-5.2-5.2H9.7a5.2 5.2 0 0 0-5.2 5.2v1.3', 'M12 3.3a4.2 4.2 0 1 0 0 8.4 4.2 4.2 0 0 0 0-8.4Z'],
  ai: ['M12 3.2 13.9 8l4.8 1.9-4.8 1.9L12 16.6l-1.9-4.8L5.3 9.9 10.1 8 12 3.2Z', 'M18.6 15.4l.9 2.3 2.3.9-2.3.9-.9 2.3-.9-2.3-2.3-.9 2.3-.9.9-2.3Z', 'M4.4 3.5l.6 1.5 1.5.6-1.5.6-.6 1.5L3.8 6.2 2.3 5.6l1.5-.6.6-1.5Z'],
  prompts: ['M21 11.6a8.4 8.4 0 0 1-9 8.4 9.3 9.3 0 0 1-3.6-.7L3 21l1.5-4.4A8.4 8.4 0 0 1 12 3.2a8.4 8.4 0 0 1 9 8.4Z', 'M8.5 11.5h7', 'M8.5 8h4.5'],
  totp: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M12 7.4V12l3.1 1.9'],
  pinned: ['m12 3.2 2.7 5.6 6.1.9-4.4 4.3 1 6.1-5.4-2.9-5.4 2.9 1-6.1L3.2 9.7l6.1-.9L12 3.2Z'],
  push: ['m21.4 3.6-8.8 17.6-3-7.2-7.2-3L21.4 3.6Z', 'M21.4 3.6 12 12.4'],
  search: ['M11 4.2a6.8 6.8 0 1 0 0 13.6 6.8 6.8 0 0 0 0-13.6Z', 'm20.2 20.2-3.7-3.7'],
  x: ['M6 6l12 12', 'M18 6 6 18'],
  refresh: ['M20.2 11.2a8.2 8.2 0 1 0-2.4 5.8', 'M20.4 4.8v6.4h-6.4'],
  eye: ['M2.2 12S5.8 5.6 12 5.6 21.8 12 21.8 12 18.2 18.4 12 18.4 2.2 12 2.2 12Z', 'M12 9.2a2.8 2.8 0 1 0 0 5.6 2.8 2.8 0 0 0 0-5.6Z'],
  'eye-off': ['M3 3l18 18', 'M10.6 6.1a9.7 9.7 0 0 1 1.4-.1c6.2 0 9.8 6.4 9.8 6.4a17.7 17.7 0 0 1-2.9 3.8', 'M6.5 6.7A16.9 16.9 0 0 0 2.2 12S5.8 18.4 12 18.4a9.9 9.9 0 0 0 4.2-.9', 'M9.9 9.9a2.8 2.8 0 0 0 3.9 3.9'],
  keyboard: ['M3 6.2h18a1.2 1.2 0 0 1 1.2 1.2v9.2a1.2 1.2 0 0 1-1.2 1.2H3a1.2 1.2 0 0 1-1.2-1.2V7.4A1.2 1.2 0 0 1 3 6.2Z', 'M6.2 10h.01', 'M9.8 10h.01', 'M13.4 10h.01', 'M17 10h.01', 'M7.4 14h9.2'],
  logout: ['M9.4 21H5.2A1.2 1.2 0 0 1 4 19.8V4.2A1.2 1.2 0 0 1 5.2 3h4.2', 'm16 17 4.8-5L16 7', 'M9.6 12h11'],
  menu: ['M4 6h16', 'M4 12h16', 'M4 18h16'],
  copy: ['M9.2 8.8h9.6a1.2 1.2 0 0 1 1.2 1.2v9.6a1.2 1.2 0 0 1-1.2 1.2H9.2a1.2 1.2 0 0 1-1.2-1.2V10a1.2 1.2 0 0 1 1.2-1.2Z', 'M5.2 15.2H4a1.2 1.2 0 0 1-1.2-1.2V4.4A1.2 1.2 0 0 1 4 3.2h9.6A1.2 1.2 0 0 1 14.8 4.4v1.2'],
  check: ['m4.4 12.6 4.8 4.8L19.8 6.8'],
  external: ['M14 3.6h6.4V10', 'M20.4 3.6 11 13', 'M18 13.6v5.2a1.2 1.2 0 0 1-1.2 1.2H4.8a1.2 1.2 0 0 1-1.2-1.2V6.4a1.2 1.2 0 0 1 1.2-1.2h5.2'],
  folder: ['M3 6.8A1.2 1.2 0 0 1 4.2 5.6h4.4l2 2.8h9.2A1.2 1.2 0 0 1 21 9.6v8.4a1.2 1.2 0 0 1-1.2 1.2H4.2A1.2 1.2 0 0 1 3 18V6.8Z'],
  back: ['M19.2 12H4.8', 'm11 18.2-6.2-6.2L11 5.8'],
  chevron: ['m6 9.2 6 6 6-6'],
  sun: ['M12 7.6a4.4 4.4 0 1 0 0 8.8 4.4 4.4 0 0 0 0-8.8Z', 'M12 2v2.2', 'M12 19.8V22', 'M4.6 4.6 6.2 6.2', 'M17.8 17.8l1.6 1.6', 'M2 12h2.2', 'M19.8 12H22', 'M4.6 19.4 6.2 17.8', 'M17.8 6.2l1.6-1.6'],
  moon: ['M20.4 15.1A8.6 8.6 0 0 1 8.9 3.6 8.6 8.6 0 1 0 20.4 15.1Z'],
  lock: ['M5.8 10.8h12.4A1.2 1.2 0 0 1 19.4 12v8.4a1.2 1.2 0 0 1-1.2 1.2H5.8a1.2 1.2 0 0 1-1.2-1.2V12a1.2 1.2 0 0 1 1.2-1.2Z', 'M8.2 10.8V7.6a3.8 3.8 0 1 1 7.6 0v3.2'],
  key: ['M15.4 3.2a5.4 5.4 0 0 0-5.1 7.2L3.2 17.5V21h3.5l.9-1v-2h2v-2h2l1.3-1.3a5.4 5.4 0 1 0 2.5-12.5Z', 'M16.4 7.4h.01'],
  terminal: ['m5 8.2 4 3.9-4 3.9', 'M12.4 16h6.4'],
  alert: ['M12 3.2 2.8 20h18.4L12 3.2Z', 'M12 9.2v4.4', 'M12 17h.01'],
  info: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M12 11v5.2', 'M12 7.8h.01'],
  hash: ['M5 9.2h14', 'M5 14.8h14', 'M10.2 3.6 8.2 20.4', 'M15.8 3.6l-2 16.8'],
  code: ['m8 7-5 5 5 5', 'm16 7 5 5-5 5'],
  mail: ['M3.2 7a1.2 1.2 0 0 1 1.2-1.2h15.2A1.2 1.2 0 0 1 20.8 7v10a1.2 1.2 0 0 1-1.2 1.2H4.4A1.2 1.2 0 0 1 3.2 17V7Z', 'm3.4 7.4 8.6 5.6 8.6-5.6'],
  phone: ['M8.4 3.2H6.2a2 2 0 0 0-2 2.1c.1 8.6 7.3 15.8 15.9 15.9a2 2 0 0 0 2.1-2v-2.2l-4.9-1.9-2 2a12.4 12.4 0 0 1-6.9-6.9l2-2L8.4 3.2Z'],
  globe: ['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z', 'M3.2 12h17.6', 'M12 3c2.9 3.6 2.9 14.4 0 18', 'M12 3c-2.9 3.6-2.9 14.4 0 18'],
  type: ['M4 7.2V5.4h16v1.8', 'M12 5.4v13.2', 'M9 18.6h6'],
  list: ['M8.2 6h12.4', 'M8.2 12h12.4', 'M8.2 18h12.4', 'M3.8 6h.01', 'M3.8 12h.01', 'M3.8 18h.01'],
  dice: ['M5 3.4h14a1.2 1.2 0 0 1 1.2 1.2v14.8a1.2 1.2 0 0 1-1.2 1.2H5a1.2 1.2 0 0 1-1.2-1.2V4.6A1.2 1.2 0 0 1 5 3.4Z', 'M8.4 8h.01', 'M15.6 8h.01', 'M12 12h.01', 'M8.4 16h.01', 'M15.6 16h.01'],
  server: ['M4.2 4h15.6v5.2H4.2z', 'M4.2 14.8h15.6V20H4.2z', 'M7.4 6.6h.01', 'M7.4 17.4h.01'],
  shield: ['M12 3.2l7 3v5c0 4.5-3 8-7 9.8-4-1.8-7-5.3-7-9.8v-5l7-3Z', 'm9.2 12 2 2 3.8-3.9'],
  clock: ['M12 3.2a8.8 8.8 0 1 0 0 17.6 8.8 8.8 0 0 0 0-17.6Z', 'M12 7.4V12l3.2 1.9'],
  plus: ['M12 5v14', 'M5 12h14'],
  inbox: ['M3.2 13.2h5l1 2.2h5.6l1-2.2h5', 'M5.6 4.8h12.8l2.4 8.4v5.2a1.2 1.2 0 0 1-1.2 1.2H4.4a1.2 1.2 0 0 1-1.2-1.2v-5.2l2.4-8.4Z'],
  spark: ['M12 3.2 13.7 8l4.8 1.7-4.8 1.7L12 16.2l-1.7-4.8L5.5 9.7 10.3 8 12 3.2Z'],
  fingerprint: ['M12 4.2a7.8 7.8 0 0 0-7.8 7.8', 'M12 7.6a4.4 4.4 0 0 1 4.4 4.4c0 2.4-.6 4.4-1.6 6', 'M7.6 12a4.4 4.4 0 0 1 4.4-4.4', 'M9 19.2c.8-1.6 1.2-3.4 1.2-5.2', 'M12 12c0 2-.3 3.8-1 5.4'],
  dot: ['M12 12h.01']
};

function svgNode(tag, attrs) {
  const node = document.createElementNS(SVG_NS, tag);
  if (attrs) {
    for (const key in attrs) {
      if (Object.prototype.hasOwnProperty.call(attrs, key)) node.setAttribute(key, attrs[key]);
    }
  }
  return node;
}

function svgIcon(name, size) {
  const px = size || 16;
  const svg = svgNode('svg', {
    width: px, height: px, viewBox: '0 0 24 24',
    fill: 'none', stroke: 'currentColor', 'stroke-width': '1.8',
    'stroke-linecap': 'round', 'stroke-linejoin': 'round',
    'aria-hidden': 'true', focusable: 'false'
  });
  const paths = ICONS[name] || ICONS.dot;
  for (let i = 0; i < paths.length; i++) svg.appendChild(svgNode('path', { d: paths[i] }));
  return svg;
}

function brandMark(size) {
  const px = size || 24;
  const svg = svgNode('svg', { width: px, height: px, viewBox: '0 0 40 40', fill: 'none', 'aria-hidden': 'true', focusable: 'false' });
  svg.appendChild(svgNode('rect', {
    x: '1.6', y: '1.6', width: '36.8', height: '36.8', rx: '11.6',
    fill: 'var(--accent-soft)', stroke: 'var(--border-accent)', 'stroke-width': '1.4'
  }));
  svg.appendChild(svgNode('path', { d: 'M12 12.4h16', stroke: 'var(--accent)', 'stroke-width': '2.2', 'stroke-linecap': 'round' }));
  svg.appendChild(svgNode('path', { d: 'M12 27.6h16', stroke: 'var(--accent)', 'stroke-width': '2.2', 'stroke-linecap': 'round' }));
  svg.appendChild(svgNode('circle', { cx: '20', cy: '17.2', r: '3.4', fill: 'var(--accent)' }));
  svg.appendChild(svgNode('path', { d: 'M18.5 20.2l-.9 5h4.8l-.9-5z', fill: 'var(--accent)' }));
  return svg;
}

/* ============ 4. DOM / 文本 基元 ============ */

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

function clearNode(node) {
  while (node && node.firstChild) node.removeChild(node.firstChild);
}

function setIcon(slot, name, size) {
  if (!slot) return;
  clearNode(slot);
  slot.appendChild(svgIcon(name, size || 14));
}

function iconSlot(name, size, className) {
  const slot = el('span', className || 'ico');
  slot.appendChild(svgIcon(name, size || 14));
  return slot;
}

function iconButton(name, title, handler, extraClass, size) {
  const b = el('button', 'icon-btn' + (extraClass ? ' ' + extraClass : ''));
  b.type = 'button';
  b.title = title;
  b.setAttribute('aria-label', title);
  b.appendChild(svgIcon(name, size || 15));
  if (handler) b.addEventListener('click', handler);
  return b;
}

function button(label, className, handler) {
  const node = el('button', className, label);
  node.type = 'button';
  if (handler) node.addEventListener('click', handler);
  return node;
}

function str(value) {
  if (value === undefined || value === null) return '';
  return String(value);
}

function matches(query, parts) {
  if (!query) return true;
  const q = query.toLowerCase();
  for (let i = 0; i < parts.length; i++) {
    if (str(parts[i]).toLowerCase().indexOf(q) >= 0) return true;
  }
  return false;
}

function isHttpUrl(value) {
  return /^https?:\/\//i.test(str(value).trim());
}

function hostOf(url) {
  const s = str(url).trim();
  if (!s) return '';
  const m = s.match(/^https?:\/\/([^/?#]+)/i);
  return m ? m[1].replace(/^www\./i, '') : '';
}

function normText(value) {
  return str(value).toLowerCase()
    .replace(/^https?:\/\//, '')
    .replace(/^www\./, '')
    .replace(/[^a-z0-9\u4e00-\u9fa5]/g, '');
}

function firstLine(text, max) {
  const s = str(text).replace(/\s+/g, ' ').trim();
  const limit = max || 58;
  return s.length > limit ? s.slice(0, limit) + '…' : s;
}

function charCount(text) {
  return str(text).length;
}

function hashHue(text) {
  const s = str(text) || 'boxkey';
  let h = 0;
  for (let i = 0; i < s.length; i++) {
    h = (h * 31 + s.charCodeAt(i)) >>> 0;
  }
  return h % 8;
}

function monogram(text, typeName, size, withDot) {
  const title = str(text).trim();
  const first = title ? title.charAt(0) : '#';
  const node = el('span', 'mono' + (withDot ? ' type-dot-wrap' : ''), first.toUpperCase());
  const idx = hashHue(title + '|' + (typeName || ''));
  node.style.background = 'var(--mono-' + idx + '-bg)';
  node.style.color = 'var(--mono-' + idx + '-fg)';
  if (size) {
    node.style.width = size + 'px';
    node.style.height = size + 'px';
  }
  if (withDot) {
    const badge = el('span', 'type-indicator');
    badge.appendChild(svgIcon(typeIconName(typeName), 9));
    node.appendChild(badge);
  }
  return node;
}

function typeIconName(typeName) {
  if (typeName === 'account') return 'accounts';
  if (typeName === 'ai') return 'ai';
  if (typeName === 'prompt') return 'prompts';
  if (typeName === 'totp') return 'totp';
  return 'dot';
}

function typeLabel(typeName) {
  if (typeName === 'account') return t('type.account');
  if (typeName === 'ai') return t('type.ai');
  if (typeName === 'prompt') return t('type.prompt');
  if (typeName === 'totp') return t('type.totp');
  return t('type.item');
}

/* ============ 5. 提示条 / 剪贴板 ============ */

let toastSeq = 0;

function toast(message, kind) {
  const node = document.getElementById('toast');
  if (!node) return;
  const tone = kind || 'ok';
  clearNode(node);
  node.className = 'toast ' + tone;
  const iconName = tone === 'error' ? 'alert' : (tone === 'warn' ? 'alert' : 'check');
  node.appendChild(iconSlot(iconName, 15));
  node.appendChild(el('span', '', str(message)));
  toastSeq += 1;
  const seq = toastSeq;
  void node.offsetWidth;
  node.classList.add('show');
  if (state.toastTimer) clearTimeout(state.toastTimer);
  state.toastTimer = setTimeout(function () {
    if (seq === toastSeq) node.classList.remove('show');
  }, 2100);
}

async function copyText(value, silent) {
  const text = str(value);
  if (!text) {
    if (!silent) toast(t('common.nothingToCopy'), 'warn');
    return false;
  }
  let copied = false;
  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(text);
      copied = true;
    }
  } catch (e) {
    copied = false;
  }
  if (!copied) {
    try {
      const area = document.createElement('textarea');
      area.value = text;
      area.setAttribute('readonly', '');
      area.style.position = 'fixed';
      area.style.top = '0';
      area.style.left = '-9999px';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.focus();
      area.select();
      area.setSelectionRange(0, area.value.length);
      copied = document.execCommand('copy');
      document.body.removeChild(area);
    } catch (e) {
      copied = false;
    }
  }
  if (!silent) toast(copied ? t('common.copied') : t('common.copyFailed'), copied ? 'ok' : 'warn');
  return copied;
}

function copyBtn(value, opts) {
  const options = opts || {};
  const node = el('button', 'copy-btn' + (options.square ? ' square' : '') + (options.plain ? ' plain' : ''));
  node.type = 'button';
  const title = options.title || t('common.copy');
  node.title = title;
  node.setAttribute('aria-label', title);
  const slot = el('span', 'ico');
  slot.appendChild(svgIcon('copy', options.size || 12));
  node.appendChild(slot);
  let labelEl = null;
  if (options.label) {
    labelEl = el('span', '', options.label);
    node.appendChild(labelEl);
  }
  let copyTimer = 0;
  node.addEventListener('click', async function (event) {
    event.stopPropagation();
    const payload = typeof value === 'function' ? value() : value;
    const ok = await copyText(payload, true);
    if (!ok) {
      toast(t('common.copyFailed'), 'warn');
      return;
    }
    if (options.toast) toast(options.toast, 'ok');
    node.classList.add('is-copied');
    setIcon(slot, 'check', options.size || 12);
    if (labelEl) labelEl.textContent = t('common.copied');
    if (copyTimer) clearTimeout(copyTimer);
    copyTimer = setTimeout(function () {
      node.classList.remove('is-copied');
      setIcon(slot, 'copy', options.size || 12);
      if (labelEl) labelEl.textContent = options.label;
    }, 1400);
  });
  return node;
}

/* ============ 6. 主题 ============ */

const THEME_KEY = 'boxkey_lan_theme';

function readTheme() {
  try {
    const saved = localStorage.getItem(THEME_KEY);
    if (saved === 'light' || saved === 'dark') return saved;
  } catch (e) {
    // localStorage 不可用时回落到深色。
  }
  return 'dark';
}

function currentTheme() {
  return document.documentElement.getAttribute('data-theme') === 'light' ? 'light' : 'dark';
}

function applyTheme(name) {
  const theme = name === 'light' ? 'light' : 'dark';
  document.documentElement.setAttribute('data-theme', theme);
  const iconName = theme === 'light' ? 'moon' : 'sun';
  const ids = ['theme-btn', 'pair-theme-btn'];
  for (let i = 0; i < ids.length; i++) {
    const node = document.getElementById(ids[i]);
    if (node) setIcon(node, iconName, 15);
  }
}

function toggleTheme() {
  const next = currentTheme() === 'light' ? 'dark' : 'light';
  applyTheme(next);
  try {
    localStorage.setItem(THEME_KEY, next);
  } catch (e) {
    // 忽略持久化失败。
  }
  toast(next === 'light' ? t('theme.light') : t('theme.dark'), 'ok');
}

/* ============ 7. 弹层 ============ */

function openModal(opts) {
  const root = document.getElementById('modal-root');
  if (!root) return null;
  closeModal();
  state.modal = opts.name || 'modal';
  state.lastFocus = document.activeElement;
  clearNode(root);

  const layer = el('div', 'modal-layer');
  layer.setAttribute('role', 'dialog');
  layer.setAttribute('aria-modal', 'true');
  const modal = el('div', 'modal' + (opts.wide ? ' wide' : '') + (opts.narrow ? ' narrow' : ''));
  const hd = el('div', 'modal-hd');
  hd.appendChild(svgIcon(opts.icon || 'info', 15));
  hd.appendChild(el('div', 'modal-title', opts.title || ''));
  hd.appendChild(iconButton('x', t('common.closeEsc'), function () { closeModal(); }, '', 15));
  modal.appendChild(hd);

  const body = el('div', 'modal-bd');
  if (opts.body) body.appendChild(opts.body);
  modal.appendChild(body);

  const ft = el('div', 'modal-ft');
  ft.appendChild(el('span', 'spacer'));
  (opts.footer || []).forEach(function (node) { ft.appendChild(node); });
  ft.appendChild(button(t('common.closeEsc'), 'btn btn-ghost', function () { closeModal(); }));
  modal.appendChild(ft);
  layer.appendChild(modal);

  layer.addEventListener('mousedown', function (event) {
    if (event.target === layer) closeModal();
  });
  root.appendChild(layer);
  setTimeout(function () {
    const focusable = modal.querySelector('button');
    if (focusable) focusable.focus();
  }, 30);
  return modal;
}

function closeModal() {
  const root = document.getElementById('modal-root');
  if (!root) return;
  const had = state.modal;
  clearNode(root);
  state.modal = null;
  if (had && state.lastFocus && typeof state.lastFocus.focus === 'function') {
    try { state.lastFocus.focus(); } catch (e) { /* 焦点元素可能已被移除 */ }
  }
  state.lastFocus = null;
}

/* ============ 8. 语言切换按钮 ============ */

function bindLangToggle() {
  const nodes = document.querySelectorAll('[data-lang-toggle]');
  for (let i = 0; i < nodes.length; i++) {
    nodes[i].addEventListener('click', function (event) {
      event.preventDefault();
      toggleLang();
    });
  }
}
