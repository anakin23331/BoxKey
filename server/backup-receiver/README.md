# BoxKey 自建加密备份接收端（参考实现）

这是 Android 客户端 [`BackupUploader.kt`](../../app/src/main/java/com/boxkey/vault/vault/BackupUploader.kt)
（ADR-008）对应的**服务器侧参考实现**：一个只做一件事的小服务——收下 `.boxkey` 加密备份，
校验令牌与信封，原子落盘，写一行审计日志。

- **零第三方依赖**：只用 Python 3.10+ 标准库（`http.server` / `hashlib` / `hmac` / `json` / `os` /
  `pathlib` / `re` / `secrets` / `datetime`）。没有 Flask、没有 Gunicorn、没有数据库。
- **服务端不需要被信任**：备份正文是客户端用主密码（PBKDF2 600k + AES-256-GCM）加密后的密文，
  服务端拿不到主密码，也无法解密。令牌只保护"写入权"。
- **只增不删**：同名文件不覆盖，而是追加时间戳后缀；程序里没有任何删除历史备份的代码路径。

> ⚠️ 本目录提供的是**可直接部署的参考实现**，不是审计过的生产级服务。上线前请按
> [第 8 节「安全说明」](#8-安全说明) 逐条核对，尤其是 TLS 与目录权限。

---

## 1. 它长什么样

| 项目 | 值 |
|---|---|
| 上传端点 | `POST /boxkey/upload`（可用 `BOXKEY_UPLOAD_PATH` 改） |
| 健康检查 | `GET /healthz` → `200 {"ok": true}` |
| 鉴权 | `Authorization: Bearer <BOXKEY_TOKEN>`，常量时间比较 |
| 文件名 | `X-BoxKey-Filename`，白名单 `^[A-Za-z0-9._-]{1,120}\.boxkey$` |
| 请求体上限 | 40 MiB（`BOXKEY_MAX_BYTES`，41943040 字节） |
| 监听地址 | 默认 `127.0.0.1:8799`（容器内为 `0.0.0.0:8799`） |
| 落盘目录 | `BOXKEY_BACKUP_DIR`（容器内 `/data/backups`） |
| 审计日志 | `<备份目录>/upload.log`，JSONL，一次写入尝试一行（401 除外，见第 10 节） |

成功响应（`200`，`application/json`）：

```json
{"ok": true, "file": "boxkey-auto-20261011-130000.boxkey", "sha256": "<64 位十六进制>", "bytes": 123456}
```

`file` 与 `sha256` 会被客户端读取并显示（`json.optString("file")` / `json.optString("sha256")`），
可用于核对"服务器上那份"与"手机算出那份"是否一致。

失败响应（`400` / `401` / `404` / `405` / `413` / `500`，同样是 JSON，客户端会把 `error`
原文显示给用户）：

```json
{"ok": false, "error": "format 字段必须是 'boxkey-backup'，拒绝非 BoxKey 备份文件"}
```

---

## 2. 目录内容

```
server/backup-receiver/
├── server.py            # 单文件服务，全部逻辑（无依赖）
├── Dockerfile           # python:3.12-alpine，非 root 用户 boxkey，暴露 8799
├── docker-compose.yml   # 只绑定 127.0.0.1:8799，挂载 ./backups
├── nginx.conf.example   # TLS 反代示例（backup.example.com）
└── README.md            # 本文件
```

落盘后的备份目录大致长这样：

```
backups/
├── boxkey-auto-20261011-130000.boxkey
├── boxkey-auto-20261018-130000.boxkey
├── upload.log                     # JSONL 审计
└── .boxkey-auto-....part          # 仅写入过程中短暂存在
```

---

## 3. 配置项（环境变量）

| 变量 | 默认值 | 说明 |
|---|---|---|
| `BOXKEY_TOKEN` | **无，必填** | Bearer 令牌。少于 16 个字符会**拒绝启动**；只允许可见 ASCII。建议 `openssl rand -hex 32`（64 字符）。 |
| `BOXKEY_HOST` | `127.0.0.1` | 监听地址。裸机部署保持回环；容器内由 Dockerfile 设为 `0.0.0.0`（容器网络是隔离的，只有显式 `ports` 映射才可达）。 |
| `BOXKEY_PORT` | `8799` | 监听端口。 |
| `BOXKEY_BACKUP_DIR` | `./backups` | 备份目录，启动时自动创建（`0700`）并做一次真实写入探测。 |
| `BOXKEY_UPLOAD_PATH` | `/boxkey/upload` | 上传路径，必须以 `/` 开头，且不能与 `/healthz` 相同。 |
| `BOXKEY_MAX_BYTES` | `41943040`（40 MiB） | 请求体上限，单位字节。客户端本地上限是 32 MiB，反代 `client_max_body_size` 需 ≥ 本值。 |

> 令牌缺失、过短、非法，或备份目录不可写，进程都会**以非零码退出**（`SystemExit(2)`），
> 而不会带着弱配置开始监听。查看 `docker compose logs` / `journalctl` 可看到具体原因。

---

## 4. 方式一：Docker Compose（推荐）

### 4.1 准备令牌

```bash
# Linux / macOS：32 字节随机数 → 64 位十六进制
openssl rand -hex 32

# 没有 openssl 时的 Python 等价写法（Windows PowerShell 也能直接跑 python）
python -c "import secrets; print(secrets.token_hex(32))"
```

把输出保存好——**手机端和服务器端必须填同一个值**。生成后不要提交到 Git。

### 4.2 启动

```bash
cd server/backup-receiver

# 令牌只放进当前 shell 的环境变量，不写进任何文件
export BOXKEY_TOKEN='把上一步的 64 位十六进制粘贴到这里'

# 备份目录属主要对齐容器内的 boxkey 用户（UID/GID 10001）
mkdir -p backups
sudo chown -R 10001:10001 backups
chmod 700 backups

docker compose up -d
docker compose logs -f          # 看到 "已启动 ... 监听地址：0.0.0.0:8799" 即成功
```

Windows PowerShell 里对应：

```powershell
$env:BOXKEY_TOKEN = '把令牌粘贴到这里'
New-Item -ItemType Directory -Force backups | Out-Null
docker compose up -d
docker compose logs -f
```

> **为什么目录属主是 10001？** 容器以非 root 的 `boxkey` 用户运行，bind mount 会保留宿主机
> 属主。不 chown 的话服务仍能启动（启动探测会失败并要求修正），第一次上传也会报 500。
> 也可以先 `mkdir -p backups` 再 `docker compose up -d`，让容器建好目录后 `docker compose down`
> 再 chown，效果一样。

### 4.3 验证

```bash
curl -s http://127.0.0.1:8799/healthz
# {"ok": true}

curl -s -o /dev/null -w '%{http_code}\n' \
  -X POST http://127.0.0.1:8799/boxkey/upload \
  -H 'Authorization: Bearer 错误的令牌' \
  --data '{}'
# 401
```

真正的上传用手机 App 做，或者用一份**已经导出的**备份文件：

```bash
TOKEN='你的令牌'
FILE='/path/to/boxkey-auto-20261011-130000.boxkey'

curl -sS -X POST https://backup.example.com/boxkey/upload \
  -H "Authorization: Bearer $TOKEN" \
  -H "X-BoxKey-Filename: $(basename "$FILE")" \
  -H 'Content-Type: application/octet-stream' \
  --data-binary "@$FILE"
# {"ok": true, "file": "...", "sha256": "...", "bytes": ...}
```

再对一下服务器上的 SHA-256：

```bash
sha256sum backups/boxkey-auto-20261011-130000.boxkey
```

---

## 5. 方式二：直接跑 Python（裸机 / systemd）

要求：Python **3.10+**，无任何 pip 依赖。

### 5.1 先手动试跑

```bash
sudo useradd --system --home /var/lib/boxkey --shell /usr/sbin/nologin boxkey
sudo install -d -o boxkey -g boxkey -m 0700 /var/lib/boxkey/backups
sudo install -d -o root -g root -m 0755 /opt/boxkey
sudo install -o root -g root -m 0555 server.py /opt/boxkey/server.py

# 前台跑一次，确认能起来
sudo -u boxkey env \
  BOXKEY_TOKEN="$(openssl rand -hex 32)" \
  BOXKEY_BACKUP_DIR=/var/lib/boxkey/backups \
  python3 /opt/boxkey/server.py
```

> 上面这条命令里的令牌是**临时生成**的，只用于验证进程能启动。真正部署时请使用
> `/etc/boxkey/boxkey.env` 里固定保存的那一个，否则手机端配置会失效。

### 5.2 systemd 单元

`/etc/boxkey/boxkey.env`（权限 `0600`，属主 `root`）：

```ini
BOXKEY_TOKEN=这里放 64 位十六进制令牌
BOXKEY_HOST=127.0.0.1
BOXKEY_PORT=8799
BOXKEY_BACKUP_DIR=/var/lib/boxkey/backups
BOXKEY_UPLOAD_PATH=/boxkey/upload
```

`/etc/systemd/system/boxkey-backup-receiver.service`：

```ini
[Unit]
Description=BoxKey encrypted backup receiver
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=boxkey
Group=boxkey
EnvironmentFile=/etc/boxkey/boxkey.env
ExecStart=/usr/bin/python3 /opt/boxkey/server.py
Restart=on-failure
RestartSec=3

# 加固：服务只应写自己的备份目录
NoNewPrivileges=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectSystem=strict
ProtectHome=yes
ProtectKernelTunables=yes
ProtectKernelModules=yes
ProtectControlGroups=yes
RestrictAddressFamilies=AF_INET AF_INET6
RestrictNamespaces=yes
LockPersonality=yes
MemoryDenyWriteExecute=yes
ReadWritePaths=/var/lib/boxkey/backups

[Install]
WantedBy=multi-user.target
```

```bash
sudo chmod 600 /etc/boxkey/boxkey.env
sudo systemctl daemon-reload
sudo systemctl enable --now boxkey-backup-receiver
sudo systemctl status boxkey-backup-receiver
curl -s http://127.0.0.1:8799/healthz
```

日志在 `journalctl -u boxkey-backup-receiver -f`（只打印保存成功的文件名/大小/SHA-256，
以及未授权请求的告警；不含令牌与正文）。

---

## 6. Nginx TLS 反向代理

服务本身**不监听公网也不做 TLS**，对外只暴露 443。示例见
[`nginx.conf.example`](nginx.conf.example)，核心是这几行：

```nginx
client_max_body_size 40m;

location = /boxkey/upload {
    proxy_pass http://127.0.0.1:8799;
    proxy_set_header Host              $host;
    proxy_set_header X-Real-IP         $remote_addr;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header Authorization     $http_authorization;
    proxy_set_header X-BoxKey-Filename $http_x_boxkey_filename;
    proxy_request_buffering on;
    proxy_read_timeout 120s;
}
```

部署步骤：

1. 把 `nginx.conf.example` 里的 `backup.example.com` 全部换成**你自己的域名**。
2. 申请证书（任选一种）：
   ```bash
   sudo certbot --nginx -d 你的域名
   # 或先用 webroot 模式签证书，再让示例里的 80 端口 server 块接管 ACME
   sudo certbot certonly --webroot -w /var/www/certbot -d 你的域名
   ```
3. `sudo nginx -t && sudo systemctl reload nginx`
4. 外部验证：`curl -s https://你的域名/healthz` → `{"ok": true}`

要点：

- `client_max_body_size` **必须 ≥** `BOXKEY_MAX_BYTES`，否则 Nginx 会先返回 HTML 格式的 413
  （客户端会显示 "413 Request Entity Too Large"，功能上仍是正确拒绝，但文案不如后端的 JSON 清楚）。
- 示例里 `proxy_intercept_errors off;`，避免 Nginx 用 HTML 覆盖后端的 JSON 错误体。
- 不要给这个域名配目录浏览、不要复用它托管其它站点内容。
- 需要在代理层做限流时（可选）：
  ```nginx
  limit_req_zone $binary_remote_addr zone=boxkey_upload:10m rate=6r/m;

  location = /boxkey/upload {
      limit_req zone=boxkey_upload burst=3 nodelay;
      limit_req_status 429;
      # ...其余同上
  }
  ```
  注意客户端把非 2xx 都当失败并展示 `error`，429 会被显示成普通失败。

---

## 7. 在 BoxKey App 里填写

App 路径：**设置 → 自动备份（服务器） → 备份服务器**。两个输入框：

| 输入框 | 填什么 | 示例 |
|---|---|---|
| **接收地址** | **完整**的上传 URL（含协议与路径），不是只填域名 | `https://backup.example.com/boxkey/upload` |
| **访问令牌** | 与服务器 `BOXKEY_TOKEN` **完全一致**的字符串 | `a3f1...`（64 位十六进制） |

要点：

- 地址必须精确到 `/boxkey/upload`（或你自定义的 `BOXKEY_UPLOAD_PATH`）。只填域名会得到 404。
- 令牌**不要**加 `Bearer ` 前缀，客户端会自己拼 `Authorization: Bearer <token>`。
- 令牌输入框是密码样式，且**留空保存 = 保留已保存的令牌**；要换令牌才需要重新粘贴。
- 客户端有地址安全校验：**公网必须是 HTTPS**，明文 `http://` 只放行
  `localhost` / `127.*` / `10.*` / `192.168.*` / `172.16.*`–`172.31.*`（局域网调试用）。
  填公网 `http://` 会在手机本地就被拒绝，请求根本不会发出。
- 填完先点「立即备份并上传」。成功后设置页会显示备份文件名与大小；服务器上应立刻多出
  一个 `.boxkey` 文件和一行 `upload.log`。
- 自动备份周期是 7 天，但触发点是**主密码解锁成功的那一刻**（纯生物识别解锁不会触发；
  到期后设置页会提示，点「立即备份并上传」补一次）。上传失败不会自动重试，可用
  「重试上传最近备份」重传——文件已加密，重传不需要主密码。

---

## 8. 安全说明

**这个接收端能做什么、不能做什么**

- 能：验证令牌、拒绝非 BoxKey 信封、限制大小、防路径穿越、原子落盘、记录审计。
- 不能：解密备份。**没有主密码，服务器上的一切都是无意义的密文**。因此服务器被入侵不等于
  密码库泄露（但令牌会泄露，攻击者可以往里写垃圾文件——所以令牌要能随时更换）。
- 注意：**服务端不校验 `ciphertext` 的密码学有效性**（那需要主密码）。它只校验信封结构与
  字段类型，这足够挡住"把端点当免费网盘"的滥用，但不代表文件一定能被恢复。

**必须做到的几件事**

1. **令牌强度**：≥ 16 字符是硬下限，实际请用 32 字节随机数（64 位十六进制）。令牌可写文件，
   等同凭据，按密码管理：不写进 Git、不贴进聊天记录、不放到前端代码里。
2. **只走 HTTPS**：Bearer 头是明文的，明文 HTTP 等于把写入权送给同网段的人。8799 只监听
   `127.0.0.1`，公网入口只有 443。
3. **目录权限**：备份目录 `0700`、文件 `0600`、令牌文件 `0600`。同机其它用户不应能读备份
   （虽然它们是密文，但没必要给）。
4. **不自动删除历史**：这是刻意的。磁盘满了请人工归档，不要写定时 `rm`——滚动删除用户备份
   的收益远小于误删风险。
5. **审计日志**：`upload.log` 每行形如
   ```json
   {"time":"2026-10-11T13:00:00Z","ip":"x.x.x.x","file":"...","bytes":123456,"sha256":"...","status":"ok"}
   ```
   `status` 取 `ok` / `rejected` / `error`。日志**不含令牌与正文**。排查问题时优先看它。
6. **反代加固**：只开 443；不记录请求体；不把 `Authorization` 落到访问日志；如无需要，
   在防火墙上限制来源 IP。
7. **令牌轮换**：改 `.env` / systemd 环境文件里的 `BOXKEY_TOKEN` → 重启服务 → 在 App 里重填
   新令牌。旧令牌立即失效，历史备份不受影响（它们只依赖主密码）。
8. **备份两份**：服务器上的备份目录本身也应纳入你的（加密）异地备份策略。这里的"不删除"
   只保证程序不会主动删，不保证磁盘不会坏。

**已知边界**

- 单进程、朴素实现：40 MiB 请求体在内存中整体校验后落盘（写入本身是流式的，不额外复制）。
  个人自用足够，不建议直接拿来当多租户服务。
- 不做速率限制（示例 Nginx 里给了可选的 `limit_req`）。
- 不校验 `X-Forwarded-For`，审计日志里的 `ip` 是直连对端（在反代后通常是 `127.0.0.1`）。
  需要真实客户端 IP 时请让反代传 `X-Real-IP` 并自行扩展代码（**默认不信任任何转发头**，
  避免伪造审计记录）。

---

## 9. 排障

| 现象 | 原因 / 处理 |
|---|---|
| 启动即退出，日志写"未设置环境变量 BOXKEY_TOKEN" | 令牌没传进容器/服务。Compose 用 `export BOXKEY_TOKEN=...`；systemd 检查 `EnvironmentFile` 路径与权限。 |
| 启动即退出，日志写"BOXKEY_TOKEN 太短" | 少于 16 字符。用 `openssl rand -hex 32` 重生成。 |
| 启动即退出，日志写"备份目录不可写" | bind mount 属主不是 UID 10001（容器）或不是 `boxkey` 用户（裸机）。按第 4.2 / 5.1 节 chown。 |
| App 报 `HTTP 401：unauthorized` | 令牌不一致（多了空格/少了几位），或漏了 `Bearer`。重新粘贴，注意别带引号。 |
| App 报 `HTTP 404：not found` | 地址没写到 `/boxkey/upload`，或 `BOXKEY_UPLOAD_PATH` 改过但 App 没跟着改。 |
| App 报 `HTTP 413` | 文件超过 40 MiB，或 Nginx `client_max_body_size` 太小。两边都要 ≥ 客户端上限。 |
| App 报 `HTTP 400：format 字段必须是 'boxkey-backup'` | 传的不是 `.boxkey` 备份（比如随手传了别的 JSON）。端点按设计拒绝通用文件投递。 |
| App 报 `HTTP 500：服务器保存备份失败` | 目录权限/磁盘满。看服务端 stderr 与 `df -h`。 |
| App 报 `HTTP 405` | 方法不对（浏览器直接打开了上传地址）。上传必须是 `POST`。 |
| `curl /healthz` 通，但 App 连不上 | App 侧地址安全校验拦了公网 `http://`，或 DNS/证书有问题（证书必须是系统信任的，自签不行）。 |
| 想确认文件真的存好了 | `ls -l backups/*.boxkey` + `sha256sum`，与 App 显示的 `sha256` 比对。 |

自检清单（部署完逐条跑）：

```bash
curl -s http://127.0.0.1:8799/healthz                       # {"ok": true}
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
     http://127.0.0.1:8799/boxkey/upload --data '{}'         # 401（无令牌）
curl -s -o /dev/null -w '%{http_code}\n' -X GET \
     http://127.0.0.1:8799/boxkey/upload                     # 405
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
     http://127.0.0.1:8799/nope --data '{}'                  # 404
curl -s -o /dev/null -w '%{http_code}\n' -X POST \
     http://127.0.0.1:8799/boxkey/upload \
     -H "Authorization: Bearer $BOXKEY_TOKEN" \
     -H 'X-BoxKey-Filename: ../escape.boxkey' --data '{}'    # 400（路径穿越被拒）
```

---

## 10. 协议速查（给要改代码的人）

```
POST /boxkey/upload
Authorization: Bearer <token>
X-BoxKey-Filename: boxkey-auto-20261011-130000.boxkey     # 可省略，省略则服务端生成
Content-Type: application/octet-stream
Content-Length: <n>

{"format":"boxkey-backup","version":1,"kdf":{...},"cipher":"AES-256-GCM",
 "nonce":"<b64>","ciphertext":"<b64>"}
```

服务端处理顺序（顺序本身是安全设计的一部分）：

1. 路径匹配 → 不匹配 `404`；匹配但方法不是 `POST` → `405`。
2. `Authorization` 校验（`hmac.compare_digest`）→ 失败 `401`。这一步在读取正文之前。
3. `Content-Length` 校验（缺失/负数/非数字/超限/重复/分块）→ `413`。**同样在读正文之前拒绝。**
4. `X-BoxKey-Filename` 校验 → 非法 `400`；缺失则生成 `boxkey-<UTC 时间戳>.boxkey`。
5. 读满正文 → 算 SHA-256 → 校验信封 → 不合法 `400`。
6. 原子落盘：`.<name>.<随机>.part`（`O_CREAT|O_EXCL`，`0600`）→ `fsync` → `os.replace`。
   同名已存在则改用 `<name>-<UTC 时间戳>.boxkey`（再冲突加随机后缀），**绝不覆盖**。
7. 追加 `upload.log`，返回 `200` JSON。

另外：响应写出后会有限度地把客户端仍在发送的正文读掉再关闭连接。这是为了遵守 HTTP/1.1
的收发顺序——否则内核发 RST，OkHttp 只会看到"连接被重置"，看不到我们精心写的 `401`/`413`
错误文案。该行为受时间预算与字节上限双重约束，不会被超大请求拖住。

`upload.log` 的 `status` 取三种值：

| status | 含义 |
|---|---|
| `ok` | 已成功落盘 |
| `rejected` | 已通过鉴权，但信封/文件名为空或不合法（400） |
| `error` | 已通过校验，但写盘失败（500，通常是权限或磁盘满） |

**未通过鉴权的 401 不写入 `upload.log`**：未认证请求可以被无限重放，允许它们写盘等于把
"撑爆磁盘"的开关交给任何人。401 只在 stderr 留一行（含来源 IP），便于发现探测行为。

并发安全：落盘路径的选择与替换在同一把进程内锁下完成；审计日志用 `O_APPEND` + 锁，
保证多线程下每次写入是一整行。
