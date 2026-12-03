'use strict';

/* ============================================================
 * BoxKey LAN · i18n.js
 * ------------------------------------------------------------
 * 简体中文 / English 双语字典与切换器。
 *   · 初始语言：localStorage['boxkey_lan_lang'] → navigator.language
 *   · 所有界面文案统一通过 t(key, params) 获取
 *   · 静态节点通过 data-i18n / data-i18n-title / data-i18n-placeholder 自动填充
 * 约束：零外部依赖、零 HTML 字符串拼接。
 * ============================================================ */

const LANG_STORAGE_KEY = 'boxkey_lan_lang';

const LAN_I18N = {
  /* ---------------- 配对页 ---------------- */
  'pair.title': { zh: '连接手机密盒', en: 'Connect to your phone vault' },
  'pair.sub': {
    zh: '在下方输入手机屏幕上的 6 位数字配对码，自动建立加密通道',
    en: 'Enter the 6-digit pairing code shown on your phone to open an encrypted channel'
  },
  'pair.digitAria': { zh: '配对码数字', en: 'Pairing code digit' },
  'pair.submit': { zh: '建立加密连接', en: 'Start encrypted session' },
  'pair.secure': {
    zh: 'ChaCha20 + HMAC-SHA256 端到端加密 · 仅限当前局域网直连',
    en: 'ChaCha20 + HMAC-SHA256 end-to-end encryption · Direct LAN only'
  },
  'pair.notice': {
    zh: 'X25519 + ChaCha20 + HMAC-SHA256 · 仅限受信任私有局域网使用',
    en: 'X25519 + ChaCha20 + HMAC-SHA256 · Trusted private LAN only'
  },
  'pair.deriving': { zh: '正在派生会话密钥…', en: 'Deriving session keys…' },
  'pair.derivingSub': {
    zh: '正在派生会话密钥并建立加密通道…',
    en: 'Deriving session keys and opening the encrypted channel…'
  },
  'pair.needPin': {
    zh: '请输入手机屏幕上的 6 位数字配对码',
    en: 'Enter the 6-digit pairing code shown on your phone'
  },
  'pair.wrongPin': {
    zh: '配对码不正确，请核对手机屏幕上的 6 位数字',
    en: 'Incorrect pairing code — check the 6 digits on your phone'
  },
  'pair.locked': {
    zh: '配对失败次数过多，已锁定。请在手机上重新生成配对码。',
    en: 'Too many failed attempts. Regenerate the pairing code on your phone.'
  },
  'pair.expired': {
    zh: '手机端会话已结束，请重新打开局域网工作台',
    en: 'The phone session ended. Reopen the LAN workbench on your phone.'
  },
  'pair.httpFail': { zh: '连接失败（HTTP {status}）', en: 'Connection failed (HTTP {status})' },
  'pair.badResponse': { zh: '配对响应格式错误', en: 'Malformed pairing response' },
  'pair.invalidResponse': { zh: '配对响应无效', en: 'Invalid pairing response' },
  'pair.netFail': {
    zh: '无法连接手机端，请确认两台设备在同一局域网',
    en: 'Cannot reach the phone. Make sure both devices share the same Wi-Fi.'
  },
  'pair.retry': { zh: '连接失败，请重试', en: 'Connection failed, please retry' },
  'pair.sessionEnded': {
    zh: '手机端会话已结束或配对码已刷新，请重新输入配对码',
    en: 'The phone session ended or the code changed. Enter the pairing code again.'
  },
  'pair.disconnected': { zh: '已安全断开，请重新输入配对码', en: 'Disconnected safely. Enter the pairing code again.' },

  /* ---------------- SAS 指纹授权 ---------------- */
  'pair.sasTitle': { zh: '安全指纹', en: 'Security fingerprint' },
  'pair.sasPrompt': {
    zh: '请在手机端核对以上安全指纹完全一致后，点击「确认授权」',
    en: 'Verify that this fingerprint matches your phone exactly, then tap “Approve”.'
  },
  'pair.sasWaiting': { zh: '等待手机端确认授权…', en: 'Waiting for approval on your phone…' },
  'pair.sasCancel': { zh: '取消连接', en: 'Cancel connection' },
  'pair.sasCancelled': { zh: '已取消本次连接', en: 'Connection cancelled' },
  'pair.sasMismatch': {
    zh: '指纹不一致，已中止连接。请确认没有中间人后重试。',
    en: 'Fingerprint mismatch — connection aborted. Check for interception and retry.'
  },
  'pair.rejected': { zh: '手机端已拒绝本次授权', en: 'The phone rejected this approval' },
  'pair.verified': { zh: '指纹已验证', en: 'Fingerprint verified' },

  /* ---------------- 通用 ---------------- */
  'common.cancel': { zh: '取消', en: 'Cancel' },
  'common.close': { zh: '关闭', en: 'Close' },
  'common.closeEsc': { zh: '关闭 (Esc)', en: 'Close (Esc)' },
  'common.copy': { zh: '复制', en: 'Copy' },
  'common.copied': { zh: '已复制', en: 'Copied' },
  'common.copyFailed': { zh: '复制失败，请长按选择', en: 'Copy failed — long-press to select' },
  'common.nothingToCopy': { zh: '没有可复制的内容', en: 'Nothing to copy' },
  'common.show': { zh: '显示', en: 'Show' },
  'common.hide': { zh: '隐藏', en: 'Hide' },
  'common.toggleSecret': { zh: '显示 / 隐藏', en: 'Show / hide' },

  /* ---------------- 主题 / 语言 ---------------- */
  'theme.toggle': { zh: '切换主题', en: 'Toggle theme' },
  'theme.light': { zh: '已切换到浅色主题', en: 'Switched to light theme' },
  'theme.dark': { zh: '已切换到深色主题', en: 'Switched to dark theme' },
  'lang.toggle': { zh: '切换语言（中文 / English）', en: 'Switch language (English / 中文)' },
  'lang.switched': { zh: '语言已切换为简体中文', en: 'Language switched to English' },

  /* ---------------- 侧栏 / 导航 ---------------- */
  'nav.aria': { zh: '主导航', en: 'Main navigation' },
  'nav.categories': { zh: '分类', en: 'Categories' },
  'nav.all': { zh: '全部条目', en: 'All items' },
  'nav.accounts': { zh: '账号密码', en: 'Accounts' },
  'nav.ai': { zh: 'AI 配置', en: 'AI configs' },
  'nav.prompts': { zh: '提示词', en: 'Prompts' },
  'nav.totp': { zh: '2FA 动态码', en: '2FA codes' },
  'nav.pinned': { zh: '置顶收藏', en: 'Pinned' },
  'nav.push': { zh: '推送到手机', en: 'Push to phone' },
  'side.tag': { zh: '局域网', en: 'LAN' },
  'side.search': { zh: '搜索全部条目', en: 'Search all items' },
  'side.searchTitle': { zh: '聚焦搜索（/ 或 Ctrl+K）', en: 'Focus search (/ or Ctrl+K)' },
  'side.groups': { zh: '分组', en: 'Groups' },
  'side.allGroups': { zh: '全部分组', en: 'All groups' },
  'side.noGroups': { zh: '暂无分组', en: 'No groups yet' },
  'side.ungrouped': { zh: '未分组', en: 'Ungrouped' },
  'side.encTitle': { zh: '端到端已加密', en: 'End-to-end encrypted' },
  'side.remain': { zh: '剩余 {time}', en: '{time} left' },
  'side.remainIdle': { zh: '剩余 --:--', en: '--:-- left' },
  'side.drawerClose': { zh: '收起导航', en: 'Close navigation' },
  'side.drawerOpen': { zh: '打开导航', en: 'Open navigation' },

  /* ---------------- 顶栏工具 ---------------- */
  'tool.refresh': { zh: '刷新密盒', en: 'Refresh vault' },
  'tool.refreshKey': { zh: '刷新密盒 (R)', en: 'Refresh vault (R)' },
  'tool.hideAllKey': { zh: '隐藏所有明文 (H)', en: 'Hide all plaintext (H)' },
  'tool.shortcutsKey': { zh: '快捷键说明 (?)', en: 'Keyboard shortcuts (?)' },
  'tool.logout': { zh: '安全断开', en: 'Disconnect safely' },
  'tool.logoutConfirm': {
    zh: '确定要安全断开当前局域网会话吗？',
    en: 'Disconnect from this LAN session now?'
  },

  /* ---------------- 列表 ---------------- */
  'list.count': { zh: '共 {n} 项', en: '{n} item(s)' },
  'list.searchAria': { zh: '搜索条目', en: 'Search items' },
  'list.searchAll': {
    zh: '搜索标题、账号、网址、模型或备注…',
    en: 'Search titles, usernames, URLs, models or notes…'
  },
  'list.searchPrompts': {
    zh: '搜索标题、提示词正文、类型或备注…',
    en: 'Search titles, prompt bodies, types or notes…'
  },
  'list.searchAi': {
    zh: '搜索标题、BaseURL、模型或备注…',
    en: 'Search titles, BaseURLs, models or notes…'
  },
  'list.clearSearch': { zh: '清空搜索', en: 'Clear search' },
  'list.sortAria': { zh: '排序方式', en: 'Sort order' },
  'sort.default': { zh: '默认排序', en: 'Default order' },
  'sort.recent': { zh: '最近使用', en: 'Recently used' },
  'sort.name': { zh: '名称 A-Z', en: 'Name A-Z' },
  'empty.noMatch': { zh: '没有匹配的条目', en: 'No matching items' },
  'empty.noVault': { zh: '密盒里还没有内容', en: 'Your vault is still empty' },
  'empty.noMatchSub': {
    zh: '试试更短的关键词，或切换分类与分组。',
    en: 'Try a shorter keyword, or switch category and group.'
  },
  'empty.noVaultSub': {
    zh: '在手机端添加条目后点击刷新，或使用「推送到手机」直接写入。',
    en: 'Add items on your phone then refresh, or write directly with “Push to phone”.'
  },
  'list.copyPrimary': { zh: '复制主密钥', en: 'Copy primary secret' },
  'list.copyCode': { zh: '复制验证码', en: 'Copy code' },

  /* ---------------- 类型 ---------------- */
  'type.account': { zh: '账号', en: 'Account' },
  'type.ai': { zh: 'AI 配置', en: 'AI config' },
  'type.prompt': { zh: '提示词', en: 'Prompt' },
  'type.totp': { zh: '2FA', en: '2FA' },
  'type.item': { zh: '条目', en: 'Item' },
  'type.aiKeyCount': { zh: '{n} 个 Key', en: '{n} key(s)' },
  'type.promptSegments': { zh: '{n} 段正文', en: '{n} section(s)' },
  'type.totpUnnamed': { zh: '未命名 2FA', en: 'Untitled 2FA' },
  'type.totpCode': { zh: '2FA 动态码', en: '2FA code' },

  /* ---------------- 详情 ---------------- */
  'detail.emptyTitle': { zh: '从左侧选择一个条目', en: 'Select an item on the left' },
  'detail.emptySub': {
    zh: '选中后即可查看并复制完整字段。使用 ↑ ↓ 快速切换条目。',
    en: 'Pick an item to view and copy every field. Use ↑ ↓ to move quickly.'
  },
  'detail.back': { zh: '返回列表', en: 'Back to list' },
  'detail.pinned': { zh: '已置顶', en: 'Pinned' },
  'detail.credentials': { zh: '凭证', en: 'Credentials' },
  'detail.customFields': { zh: '自定义字段', en: 'Custom fields' },
  'detail.field': { zh: '字段', en: 'Field' },
  'detail.notes': { zh: '备注', en: 'Notes' },
  'detail.notesLine': { zh: '逐行复制', en: 'Line copy' },
  'detail.notesCopyAll': { zh: '复制全部', en: 'Copy all' },
  'detail.notesCopyLine': { zh: '复制这一行', en: 'Copy this line' },
  'detail.fieldUsername': { zh: '用户名', en: 'Username' },
  'detail.fieldPassword': { zh: '密码', en: 'Password' },
  'detail.fieldEmail': { zh: '邮箱', en: 'Email' },
  'detail.fieldPhone': { zh: '手机号', en: 'Phone' },
  'detail.fieldUrl': { zh: '网址', en: 'Website' },
  'detail.fieldBaseUrl': { zh: 'BaseURL', en: 'BaseURL' },
  'detail.fieldApiKey': { zh: 'API Key', en: 'API Key' },
  'detail.copyLabel': { zh: '复制{label}', en: 'Copy {label}' },
  'detail.openInBrowser': { zh: '在浏览器打开', en: 'Open in browser' },
  'detail.largeType': { zh: '大字查看', en: 'Large type' },
  'detail.largeTypeTitle': { zh: '{title} · 大字查看', en: '{title} · Large type' },
  'detail.largeTypeNote': {
    zh: '数字以蓝色、符号以粉色标记，便于在另一台设备上逐字输入。',
    en: 'Digits are blue and symbols pink, so you can retype them on another device.'
  },
  'detail.copyPassword': { zh: '复制密码', en: 'Copy password' },
  'detail.copyUsername': { zh: '复制用户名', en: 'Copy username' },
  'detail.copyEmail': { zh: '复制邮箱', en: 'Copy email' },
  'detail.largeTypePassword': { zh: '大字查看密码', en: 'View password large' },
  'detail.unnamedAccount': { zh: '未命名账号', en: 'Untitled account' },
  'strength.weak': { zh: '弱', en: 'Weak' },
  'strength.medium': { zh: '中', en: 'Fair' },
  'strength.strong': { zh: '强', en: 'Strong' },
  'strength.excellent': { zh: '极强', en: 'Excellent' },

  /* ---------------- 2FA 联动 ---------------- */
  'totp.matched': { zh: '已匹配 2FA', en: 'Matched 2FA' },
  'totp.copy': { zh: '复制 2FA', en: 'Copy 2FA' },

  /* ---------------- AI 详情 ---------------- */
  'ai.unnamed': { zh: '未命名配置', en: 'Untitled config' },
  'ai.copyBaseUrl': { zh: '复制 BaseURL', en: 'Copy BaseURL' },
  'ai.copyApiKey': { zh: '复制 API Key', en: 'Copy API Key' },
  'ai.endpoint': { zh: '接口地址', en: 'Endpoint' },
  'ai.keys': { zh: '密钥', en: 'Key' },
  'ai.keysCount': { zh: '密钥 · {n} 个', en: 'Keys · {n}' },
  'ai.keyFallback': { zh: 'Key {n}', en: 'Key {n}' },
  'ai.modelHint': {
    zh: '点击模型可切换下方代码片段中的默认模型，双击立即复制模型名。',
    en: 'Click a model to switch the snippet below; double-click to copy its name.'
  },
  'ai.modelPillTitle': {
    zh: '点击切换预览模型，双击复制模型名',
    en: 'Click to switch the preview model, double-click to copy the name'
  },
  'ai.copySnippet': { zh: '复制片段', en: 'Copy snippet' },
  'ai.noSnippet': { zh: '# 该 Key 暂无 {tab} 片段', en: '# No {tab} snippet for this key' },

  /* ---------------- 提示词详情 ---------------- */
  'prompt.unnamed': { zh: '未命名提示词', en: 'Untitled prompt' },
  'prompt.chars': { zh: '{n} 字符', en: '{n} chars' },
  'prompt.copyBody': { zh: '复制正文', en: 'Copy body' },
  'prompt.vars': { zh: '检测到模板变量', en: 'Template variables detected' },
  'prompt.varsCount': { zh: '{n} 个', en: '{n}' },
  'prompt.fillVar': { zh: '填写 {name}', en: 'Fill in {name}' },
  'prompt.preview': { zh: '实时预览', en: 'Live preview' },
  'prompt.copyFilled': { zh: '复制填充后正文', en: 'Copy filled body' },
  'prompt.body': { zh: '正文', en: 'Body' },
  'prompt.sections': { zh: '{n} 段', en: '{n} section(s)' },
  'prompt.itemName': { zh: '提示词', en: 'Prompt' },
  'prompt.extraFields': { zh: '附加字段', en: 'Extra fields' },

  /* ---------------- 2FA 看板 ---------------- */
  'board.totpTitle': { zh: '2FA 实时动态码', en: 'Live 2FA codes' },
  'board.totpSub': {
    zh: '本地实时倒计时 · 绝不传输原始密钥',
    en: 'Local countdown · raw secrets never leave your phone'
  },
  'board.searchTotp': { zh: '搜索服务商或账号', en: 'Search issuer or account' },
  'board.sync': { zh: '立即同步', en: 'Sync now' },
  'board.syncing': { zh: '正在同步动态码…', en: 'Syncing codes…' },
  'board.noMatch': { zh: '没有匹配的 2FA 条目', en: 'No matching 2FA entries' },
  'board.noTotp': { zh: '还没有 2FA 条目', en: 'No 2FA entries yet' },
  'board.noMatchSub': {
    zh: '试试服务商名称或账号的一部分。',
    en: 'Try part of the issuer name or account.'
  },
  'board.noTotpSub': {
    zh: '在手机端添加动态码后，这里会实时显示本地倒计时。',
    en: 'Add codes on your phone and their local countdown appears here.'
  },
  'board.totpIssuer': { zh: '2FA', en: '2FA' },
  'board.totpNoAccount': { zh: '未填写账号', en: 'No account set' },
  'board.totpCopyHint': { zh: '点击验证码即可复制', en: 'Tap the code to copy' },
  'board.totpCodeCopied': { zh: '验证码已复制', en: 'Code copied' },
  'board.recovery': { zh: '恢复码 (剩余 {n})', en: 'Recovery codes ({n} left)' },

  /* ---------------- 推送工作室 ---------------- */
  'push.title': { zh: '推送到手机', en: 'Push to phone' },
  'push.sub': {
    zh: '内容在浏览器内加密，手机解密后直接写入 SQLCipher 密盒',
    en: 'Encrypted in the browser, decrypted on your phone straight into its SQLCipher vault'
  },
  'push.typeAria': { zh: '推送类型', en: 'Push type' },
  'push.kindPrompt': { zh: '提示词', en: 'Prompt' },
  'push.kindAi': { zh: 'AI 配置', en: 'AI config' },
  'push.kindAccount': { zh: '账号', en: 'Account' },
  'push.submit': { zh: '加密推送到手机', en: 'Encrypt and push' },
  'push.clear': { zh: '清空表单', en: 'Clear form' },
  'push.logTitle': { zh: '本次会话推送记录', en: 'Pushes in this session' },
  'push.logEmptyTitle': { zh: '本次会话还没有推送', en: 'Nothing pushed yet' },
  'push.logEmptySub': {
    zh: '左侧填写内容后加密发送，记录只保留在当前浏览器会话中。',
    en: 'Fill the form and send encrypted; records stay only in this browser session.'
  },
  'push.note': {
    zh: '浏览器端 ChaCha20 + HMAC-SHA256 加密直达手机 SQLCipher 密盒，不经过任何第三方服务器。',
    en: 'ChaCha20 + HMAC-SHA256 from this browser straight into your phone vault — no third-party server.'
  },
  'push.fieldTitle': { zh: '标题', en: 'Title' },
  'push.fieldPromptName': { zh: '提示词名称', en: 'Prompt name' },
  'push.fieldContent': { zh: '正文', en: 'Body' },
  'push.fieldNotes': { zh: '备注', en: 'Notes' },
  'push.fieldBaseUrl': { zh: 'BaseURL', en: 'BaseURL' },
  'push.fieldKeyName': { zh: 'Key 名称', en: 'Key name' },
  'push.fieldApiKey': { zh: 'API Key', en: 'API Key' },
  'push.fieldModels': { zh: '模型列表', en: 'Models' },
  'push.fieldUsername': { zh: '用户名', en: 'Username' },
  'push.fieldPassword': { zh: '密码', en: 'Password' },
  'push.fieldEmail': { zh: '邮箱', en: 'Email' },
  'push.fieldPhone': { zh: '手机号', en: 'Phone' },
  'push.fieldUrl': { zh: '网址', en: 'Website' },
  'push.optional': { zh: '可选', en: 'Optional' },
  'push.phTitlePrompt': { zh: '例如：代码审查模板', en: 'e.g. Code review template' },
  'push.phTitleAi': { zh: '例如：OpenAI 主力账号', en: 'e.g. Main OpenAI account' },
  'push.phTitleAccount': { zh: '例如：GitHub', en: 'e.g. GitHub' },
  'push.phPromptName': { zh: '主提示词', en: 'Main prompt' },
  'push.phContent': { zh: '粘贴可直接使用的提示词内容', en: 'Paste a ready-to-use prompt' },
  'push.phBaseUrl': { zh: 'https://api.example.com/v1', en: 'https://api.example.com/v1' },
  'push.phKeyName': { zh: '默认', en: 'Default' },
  'push.phApiKey': { zh: 'sk-…', en: 'sk-…' },
  'push.phModels': { zh: '用逗号分隔，如 gpt-4o-mini, gpt-4.1', en: 'Comma separated, e.g. gpt-4o-mini, gpt-4.1' },
  'push.phUsername': { zh: '可选', en: 'Optional' },
  'push.phPassword': { zh: '可选，可一键生成强密码', en: 'Optional, one-click strong password' },
  'push.phUrl': { zh: 'https://example.com', en: 'https://example.com' },
  'push.genPassword': { zh: '生成强随机密码', en: 'Generate strong password' },
  'push.genPasswordToast': { zh: '已生成 20 位强随机密码', en: 'Generated a 20-character strong password' },
  'push.needTitle': { zh: '请填写标题', en: 'Title is required' },
  'push.needContent': { zh: '请填写提示词正文', en: 'Prompt body is required' },
  'push.needAi': { zh: 'BaseURL 与 API Key 都不能为空', en: 'BaseURL and API Key are both required' },
  'push.needAccount': {
    zh: '用户名、密码、网址至少填一项',
    en: 'Fill at least one of username, password or website'
  },
  'push.disabled': { zh: '手机端已关闭推送权限', en: 'Push is disabled on your phone' },
  'push.sending': { zh: '正在加密并推送到手机…', en: 'Encrypting and pushing to your phone…' },
  'push.sent': { zh: '已加密推送到手机密盒', en: 'Encrypted and pushed to your phone vault' },
  'push.sentShort': { zh: '已推送到手机', en: 'Pushed to your phone' },
  'push.failed': { zh: '推送失败', en: 'Push failed' },

  /* ---------------- 弹层 ---------------- */
  'modal.largeType': { zh: '大字查看', en: 'Large type' },
  'modal.recovery': { zh: '恢复码', en: 'Recovery codes' },
  'modal.shortcuts': { zh: '键盘快捷键', en: 'Keyboard shortcuts' },
  'modal.recoveryTitle': { zh: '{issuer} · 恢复码', en: '{issuer} · Recovery codes' },
  'modal.noRecovery': { zh: '该条目没有恢复码', en: 'This entry has no recovery codes' },
  'modal.copyRecovery': { zh: '复制恢复码 {n}', en: 'Copy recovery code {n}' },
  'modal.showRecovery': { zh: '显示恢复码', en: 'Show codes' },
  'modal.hideRecovery': { zh: '隐藏恢复码', en: 'Hide codes' },
  'modal.recoveryNote': {
    zh: '共 {total} 个恢复码，已使用 {used} 个。已使用的会以删除线标记。',
    en: '{total} recovery codes, {used} used. Used ones are struck through.'
  },
  'sc.focusSearch': { zh: '聚焦搜索', en: 'Focus search' },
  'sc.move': { zh: '切换条目', en: 'Move between items' },
  'sc.copyPrimary': { zh: '复制当前条目的主密钥', en: 'Copy the selected item’s primary secret' },
  'sc.hideAll': { zh: '隐藏所有敏感明文', en: 'Hide all sensitive plaintext' },
  'sc.refresh': { zh: '刷新密盒', en: 'Refresh the vault' },
  'sc.shortcuts': { zh: '打开 / 关闭快捷键说明', en: 'Toggle this shortcut sheet' },
  'sc.escape': { zh: '关闭弹窗，或清空搜索', en: 'Close a dialog, or clear the search' },
  'sc.or': { zh: '或', en: 'or' },

  /* ---------------- 提示 ---------------- */
  'toast.vaultRefreshed': { zh: '密盒已刷新', en: 'Vault refreshed' },
  'toast.loadFailed': { zh: '加载失败', en: 'Failed to load' },
  'toast.secretsHidden': { zh: '已隐藏所有敏感明文', en: 'All sensitive plaintext hidden' },
  'toast.noPrimary': { zh: '当前条目没有可复制的主密钥', en: 'This item has no copyable primary secret' },
  'toast.netBroken': {
    zh: '网络连接中断，请确认手机端局域网服务仍在运行',
    en: 'Network lost — check that the phone’s LAN service is still running'
  },
  'toast.badServerResponse': { zh: '服务器响应格式错误', en: 'Malformed server response' },
  'toast.envelopeFailed': { zh: '密文校验失败，请重新配对当前会话', en: 'Envelope verification failed — pair again' },
  'toast.httpError': { zh: '请求失败（HTTP {status}）', en: 'Request failed (HTTP {status})' },
  'toast.notPaired': { zh: '尚未与手机配对', en: 'Not paired with the phone yet' }
};

/** 当前语言（'zh' | 'en'）。 */
let LAN_LANG = 'zh';

/** 读取初始语言：localStorage → navigator.language → zh。 */
function detectLang() {
  let saved = '';
  try {
    saved = String(localStorage.getItem(LANG_STORAGE_KEY) || '');
  } catch (e) {
    saved = '';
  }
  if (saved === 'zh' || saved === 'en') return saved;
  let nav = '';
  try {
    nav = String((typeof navigator !== 'undefined' && navigator.language) || '');
  } catch (e) {
    nav = '';
  }
  return /^en/i.test(nav) ? 'en' : 'zh';
}

/** 取词并做 `{param}` 插值；缺失词条回落到中文，再回落到 key 本身。 */
function t(key, params) {
  const entry = LAN_I18N[key];
  let text = entry ? (entry[LAN_LANG] || entry.zh || key) : key;
  if (params) {
    for (const name in params) {
      if (!Object.prototype.hasOwnProperty.call(params, name)) continue;
      text = text.split('{' + name + '}').join(String(params[name]));
    }
  }
  return text;
}

/** 当前语言下该 key 是否存在（用于可选文案）。 */
function hasPhrase(key) {
  return Object.prototype.hasOwnProperty.call(LAN_I18N, key);
}

/** 同步 <html lang> 与语言切换按钮的高亮状态。 */
function paintLangButtons() {
  const nodes = document.querySelectorAll('[data-lang-opt]');
  for (let i = 0; i < nodes.length; i++) {
    const node = nodes[i];
    node.classList.toggle('active', node.getAttribute('data-lang-opt') === LAN_LANG);
    node.setAttribute('aria-pressed', node.getAttribute('data-lang-opt') === LAN_LANG ? 'true' : 'false');
  }
  document.documentElement.setAttribute('lang', LAN_LANG === 'en' ? 'en' : 'zh-CN');
}

/** 填充静态 DOM：data-i18n → textContent，data-i18n-* → 对应属性。 */
function applyStaticI18n() {
  const textNodes = document.querySelectorAll('[data-i18n]');
  for (let i = 0; i < textNodes.length; i++) {
    const node = textNodes[i];
    node.textContent = t(node.getAttribute('data-i18n'));
  }
  const attrNodes = document.querySelectorAll('[data-i18n-title]');
  for (let i = 0; i < attrNodes.length; i++) {
    const node = attrNodes[i];
    const label = t(node.getAttribute('data-i18n-title'));
    node.setAttribute('title', label);
    node.setAttribute('aria-label', label);
  }
  const placeNodes = document.querySelectorAll('[data-i18n-placeholder]');
  for (let i = 0; i < placeNodes.length; i++) {
    placeNodes[i].setAttribute('placeholder', t(placeNodes[i].getAttribute('data-i18n-placeholder')));
  }
  const ariaNodes = document.querySelectorAll('[data-i18n-aria]');
  for (let i = 0; i < ariaNodes.length; i++) {
    ariaNodes[i].setAttribute('aria-label', t(ariaNodes[i].getAttribute('data-i18n-aria')));
  }
  paintLangButtons();
}

/**
 * 切换语言并广播。
 *
 * @param {string} lang 'zh' | 'en'
 * @param {boolean} [silent] 为 true 时不弹提示
 */
function setLang(lang, silent) {
  const next = lang === 'en' ? 'en' : 'zh';
  const changed = next !== LAN_LANG;
  LAN_LANG = next;
  try {
    localStorage.setItem(LANG_STORAGE_KEY, next);
  } catch (e) {
    // localStorage 不可用时仅影响持久化，不影响本次切换。
  }
  applyStaticI18n();
  if (typeof onLangChanged === 'function') onLangChanged();
  if (changed && !silent && typeof toast === 'function') toast(t('lang.switched'), 'ok');
  return LAN_LANG;
}

/** 在两种语言之间切换。 */
function toggleLang() {
  return setLang(LAN_LANG === 'zh' ? 'en' : 'zh');
}

LAN_LANG = detectLang();
