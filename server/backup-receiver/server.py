#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""BoxKey 自建加密备份接收端（参考实现，零第三方依赖，Python 3.10+）。

职责只有一件事：接收 Android 客户端 ``BackupUploader.kt`` 发来的
``POST /boxkey/upload``，校验 Bearer 令牌与 ``.boxkey`` 信封，然后把**原始字节**
原子落盘并追加一行 JSONL 审计日志。

协议（与客户端逐字节对齐）：

* 端点：``POST $BOXKEY_UPLOAD_PATH``（默认 ``/boxkey/upload``）、``GET /healthz``
* 鉴权：``Authorization: Bearer <BOXKEY_TOKEN>``（``hmac.compare_digest`` 常数时间比较）
* 文件名：``X-BoxKey-Filename``，白名单正则 ``^[A-Za-z0-9._-]{1,120}\\.boxkey$``
* 上限：``BOXKEY_MAX_BYTES``（默认 40 MiB），超限在读取请求体之前就以 413 拒绝
* 信封：必须是 UTF-8 JSON 对象，含 ``format == "boxkey-backup"``、整数 ``version >= 1``、
  非空字符串 ``ciphertext``；不满足即 400，避免端点被当成通用文件投递箱
* 成功：``200`` + ``{"ok": true, "file": ..., "sha256": ..., "bytes": ...}``
* 失败：``400/401/404/405/413/500`` + ``{"ok": false, "error": ...}``

安全边界：

* 令牌只从环境变量读取，长度不足 16 字符直接拒绝启动；日志与响应里绝不回显令牌。
* 落盘路径严格限制为备份目录的直接子项（``resolved.parent == backup_dir``）。
* 临时文件以 ``O_CREAT | O_EXCL`` + ``0600`` 创建、``fsync`` 后 ``os.replace``；
  同名文件已存在时追加时间戳/随机后缀，**任何情况下都不覆盖、不删除历史备份**。
* 备份正文本身就是客户端的 AES-256-GCM 密文，服务端拿不到主密码，也无需被信任。
"""

import hashlib
import hmac
import json
import os
import re
import secrets
import sys
import threading
import time
import traceback
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

# ---------------------------------------------------------------------------
# 常量与配置
# ---------------------------------------------------------------------------

HEALTH_PATH = "/healthz"
DEFAULT_UPLOAD_PATH = "/boxkey/upload"
DEFAULT_HOST = "127.0.0.1"
DEFAULT_PORT = 8799
DEFAULT_MAX_BYTES = 40 * 1024 * 1024  # 40 MiB
DEFAULT_BACKUP_DIR = "./backups"
MIN_TOKEN_LEN = 16

ENVELOPE_FORMAT = "boxkey-backup"
SUFFIX = ".boxkey"

# 客户端文件名白名单：主体 1-120 个安全字符 + 固定 .boxkey 后缀。
# `/`、`\`、空字节、`..` 都无法通过该正则；解析后仍会再做一次目录归属校验。
FILENAME_RE = re.compile(r"^[A-Za-z0-9._-]{1,120}\.boxkey$")

# 整个进程内串行化“选名 + 落盘”，避免并发上传在“检查是否存在”和 replace 之间撞名。
_WRITE_LOCK = threading.Lock()
# 审计日志用 O_APPEND 追加，再配一把锁保证多线程下一次写入就是完整一行。
_AUDIT_LOCK = threading.Lock()


class Config:
    """启动时一次性解析好的不可变配置。"""

    __slots__ = ("token", "host", "port", "backup_dir", "upload_path", "max_bytes")

    def __init__(self, token, host, port, backup_dir, upload_path, max_bytes):
        self.token = token
        self.host = host
        self.port = port
        self.backup_dir = backup_dir
        self.upload_path = upload_path
        self.max_bytes = max_bytes


def _config_error(message):
    """启动期配置错误：打印原因并以非零码退出（绝不带着弱配置开始监听）。"""
    print("[boxkey] 启动失败：%s" % message, file=sys.stderr)
    raise SystemExit(2)


def _load_config():
    raw_token = os.environ.get("BOXKEY_TOKEN")
    if raw_token is None:
        _config_error(
            "未设置环境变量 BOXKEY_TOKEN。请生成一个高熵随机令牌，例如："
            "openssl rand -hex 32"
        )
    token = raw_token.strip()
    if len(token) < MIN_TOKEN_LEN:
        _config_error(
            "BOXKEY_TOKEN 太短（当前 %d 个字符，至少需要 %d 个）。"
            "建议：openssl rand -hex 32" % (len(token), MIN_TOKEN_LEN)
        )
    # HTTP 头只能安全携带可见 ASCII；含空白/控制字符的令牌客户端也发不出来。
    for ch in token:
        if not (0x21 <= ord(ch) <= 0x7E):
            _config_error("BOXKEY_TOKEN 只能包含可见 ASCII 字符（不能有空格、换行或中文）。")

    host = os.environ.get("BOXKEY_HOST", DEFAULT_HOST).strip() or DEFAULT_HOST

    raw_port = os.environ.get("BOXKEY_PORT", str(DEFAULT_PORT)).strip()
    if not re.fullmatch(r"[0-9]{1,5}", raw_port):
        _config_error("BOXKEY_PORT 必须是 1-65535 的整数，当前为 %r" % raw_port)
    port = int(raw_port)
    if not 1 <= port <= 65535:
        _config_error("BOXKEY_PORT 超出范围（1-65535）：%d" % port)

    raw_max = os.environ.get("BOXKEY_MAX_BYTES", str(DEFAULT_MAX_BYTES)).strip()
    if not re.fullmatch(r"[0-9]+", raw_max):
        _config_error("BOXKEY_MAX_BYTES 必须是非负整数（单位：字节），当前为 %r" % raw_max)
    max_bytes = int(raw_max)
    if max_bytes <= 0:
        _config_error("BOXKEY_MAX_BYTES 必须大于 0，当前为 %d" % max_bytes)

    upload_path = os.environ.get("BOXKEY_UPLOAD_PATH", DEFAULT_UPLOAD_PATH).strip()
    upload_path = upload_path or DEFAULT_UPLOAD_PATH
    if not upload_path.startswith("/"):
        _config_error("BOXKEY_UPLOAD_PATH 必须以 / 开头，当前为 %r" % upload_path)
    if "?" in upload_path or "#" in upload_path:
        _config_error("BOXKEY_UPLOAD_PATH 不能包含 ? 或 #")
    for ch in upload_path:
        if ch.isspace() or ord(ch) < 0x20 or ord(ch) == 0x7F:
            _config_error("BOXKEY_UPLOAD_PATH 不能包含空白或控制字符。")
    if upload_path == HEALTH_PATH:
        _config_error("BOXKEY_UPLOAD_PATH 不能与健康检查路径 %s 相同。" % HEALTH_PATH)

    raw_dir = os.environ.get("BOXKEY_BACKUP_DIR", DEFAULT_BACKUP_DIR).strip()
    raw_dir = raw_dir or DEFAULT_BACKUP_DIR
    try:
        backup_dir = Path(raw_dir).expanduser().resolve()
    except (OSError, RuntimeError) as exc:
        _config_error("无法解析 BOXKEY_BACKUP_DIR（%r）：%s" % (raw_dir, exc))

    try:
        backup_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    except OSError as exc:
        _config_error("无法创建备份目录 %s：%s" % (backup_dir, exc))
    if not backup_dir.is_dir():
        _config_error("BOXKEY_BACKUP_DIR 指向的不是目录：%s" % backup_dir)

    # 真写一个探针文件，比 os.access 可靠（尤其是 root 与只读挂载的场景）。
    probe = backup_dir / (".write-test-%s" % secrets.token_hex(4))
    try:
        probe_fd = os.open(probe, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    except OSError as exc:
        _config_error("备份目录不可写 %s：%s" % (backup_dir, exc))
    else:
        os.close(probe_fd)
        try:
            probe.unlink()
        except OSError:
            pass

    return Config(
        token=token,
        host=host,
        port=port,
        backup_dir=backup_dir,
        upload_path=upload_path,
        max_bytes=max_bytes,
    )


# ---------------------------------------------------------------------------
# 信封校验 / 文件名 / 原子落盘
# ---------------------------------------------------------------------------


def _utc_now_iso():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _utc_stamp():
    return datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%SZ")


def _auto_filename():
    """客户端没带 X-BoxKey-Filename 时的兜底文件名。"""
    return "boxkey-%s%s" % (_utc_stamp(), SUFFIX)


def _validate_envelope(body):
    """校验请求体是不是一个 BoxKey 备份信封；返回错误文案，合法则返回 None。"""
    try:
        text = body.decode("utf-8")
    except UnicodeDecodeError:
        return "请求体不是合法的 UTF-8 文本"
    try:
        envelope = json.loads(text)
    except RecursionError:
        return "请求体 JSON 嵌套过深，拒绝解析"
    except ValueError:
        return "请求体不是合法的 JSON"
    if not isinstance(envelope, dict):
        return "请求体 JSON 顶层必须是对象"
    if envelope.get("format") != ENVELOPE_FORMAT:
        return "format 字段必须是 %r，拒绝非 BoxKey 备份文件" % ENVELOPE_FORMAT
    version = envelope.get("version")
    # bool 是 int 的子类，必须显式排除，否则 true 会被当成版本 1。
    if isinstance(version, bool) or not isinstance(version, int) or version < 1:
        return "version 字段必须是 >= 1 的整数"
    ciphertext = envelope.get("ciphertext")
    if not isinstance(ciphertext, str) or not ciphertext.strip():
        return "ciphertext 字段必须是非空字符串"
    return None


def _choose_filename(backup_dir, requested):
    """返回一个当前不存在的文件名；已存在时追加 UTC 时间戳/随机后缀，绝不覆盖。"""
    if not os.path.lexists(backup_dir / requested):
        return requested

    stem = requested[: -len(SUFFIX)]
    stamp = _utc_stamp()
    for attempt in range(1000):
        suffix = "-%s" % stamp if attempt == 0 else "-%s-%s" % (stamp, secrets.token_hex(2))
        room = 120 - len(suffix)
        base = stem[:room] if room > 0 else ""
        if not base:
            base = "boxkey"
        candidate = base + suffix + SUFFIX
        if not os.path.lexists(backup_dir / candidate):
            return candidate
    raise RuntimeError("无法为备份生成不冲突的文件名")


def _fsync_directory(directory):
    """尽量 fsync 目录项，保证 rename 之后的目录结构也落盘（Windows 不支持则跳过）。"""
    if os.name == "nt":
        return
    try:
        dir_fd = os.open(directory, os.O_RDONLY)
    except OSError:
        return
    try:
        os.fsync(dir_fd)
    except OSError:
        pass
    finally:
        os.close(dir_fd)


def _store(backup_dir, body, requested_name):
    """把原始请求体原子写入备份目录，返回最终文件名。

    ``_WRITE_LOCK`` 串行化「选名 + 落盘」。若最终名字在 replace 前被外部进程抢先创建，
    换一个带时间戳/随机后缀的名字重试，**绝不覆盖已有文件**。
    """
    last_error = None
    with _WRITE_LOCK:
        for _ in range(5):
            final_name = _choose_filename(backup_dir, requested_name)
            final_path = backup_dir / final_name

            # 纵深防御：即使文件名正则将来被放宽，落盘目标也必须是备份目录的直接子项。
            resolved = final_path.resolve()
            if resolved.parent != backup_dir:
                raise ValueError("目标路径越出备份目录：%s" % final_name)
            if resolved.name != final_name:
                raise ValueError("文件名在解析后发生变化：%s" % final_name)

            temp_path = backup_dir / (".%s.%s.part" % (final_name, secrets.token_hex(8)))
            flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
            flags |= getattr(os, "O_NOFOLLOW", 0)
            flags |= getattr(os, "O_BINARY", 0)

            fd = -1
            created = False
            try:
                fd = os.open(temp_path, flags, 0o600)
                created = True  # 从此这个临时文件归我们所有，才允许清理
                with os.fdopen(fd, "wb") as handle:
                    fd = -1  # 所有权已交给 fdopen
                    # os.open 的 mode 会被 umask 削弱，在 fd 上显式再设一次（0600）。
                    if hasattr(os, "fchmod"):
                        os.fchmod(handle.fileno(), 0o600)
                    handle.write(body)
                    handle.flush()
                    os.fsync(handle.fileno())

                # 备份只增不改：最终名字在持锁期间已确认不存在，落盘前再确认一次。
                if os.path.lexists(final_path):
                    raise FileExistsError("目标备份文件已存在：%s" % final_name)
                os.replace(temp_path, final_path)
                created = False  # 已被 replace 掉，无需清理
                _fsync_directory(backup_dir)
                return final_name
            except FileExistsError as exc:
                # 临时名或最终名被抢先创建：清理（仅限自己的临时文件）后换名重试。
                last_error = exc
            finally:
                if fd >= 0:
                    try:
                        os.close(fd)
                    except OSError:
                        pass
                if created:
                    try:
                        os.unlink(temp_path)
                    except OSError:
                        pass

        raise RuntimeError(
            "无法为备份生成不冲突的文件名（多次重试仍冲突）：%s" % last_error
        )


def _append_audit(config, ip, filename, size, digest, status):
    """向 <backup_dir>/upload.log 追加一行 JSONL 审计记录（不含令牌/正文）。"""
    record = {
        "time": _utc_now_iso(),
        "ip": ip,
        "file": filename,
        "bytes": int(size),
        "sha256": digest,
        "status": status,
    }
    line = json.dumps(record, ensure_ascii=False, separators=(",", ":")) + "\n"
    data = line.encode("utf-8")
    try:
        with _AUDIT_LOCK:
            fd = os.open(
                config.backup_dir / "upload.log",
                os.O_WRONLY | os.O_CREAT | os.O_APPEND,
                0o600,
            )
            try:
                # os.write 对普通文件基本是一次写完，但仍循环以防短写导致 JSONL 半行。
                written = 0
                while written < len(data):
                    written += os.write(fd, data[written:])
                os.fsync(fd)
            finally:
                os.close(fd)
    except OSError as exc:
        # 审计失败不回滚已落盘的备份：文件已经在磁盘上，让客户端重试只会产生重复副本。
        print("[boxkey] 警告：审计日志写入失败：%s" % exc, file=sys.stderr)


# ---------------------------------------------------------------------------
# HTTP 层
# ---------------------------------------------------------------------------


class BackupHTTPServer(ThreadingHTTPServer):
    """带配置的 ThreadingHTTPServer；每个请求一个线程，慢客户端不会阻塞其他人。"""

    daemon_threads = True
    allow_reuse_address = True
    request_queue_size = 64

    def __init__(self, address, handler_class, config):
        self.config = config
        super().__init__(address, handler_class)


class BoxKeyBackupHandler(BaseHTTPRequestHandler):
    server_version = "BoxKeyBackupReceiver/1.0"
    sys_version = ""
    protocol_version = "HTTP/1.1"
    timeout = 120  # 读完一个请求（含 40MB 正文）的上限

    # -- 基础工具 ---------------------------------------------------------

    @property
    def config(self):
        return self.server.config

    def version_string(self):
        # 默认实现会拼成 "BoxKeyBackupReceiver/1.0 "（Python 版本为空时留个尾空格）。
        return self.server_version

    def log_message(self, fmt, *args):
        # 默认实现会把未净化的请求行写进 stderr，存在日志注入风险；
        # 这里静默，业务侧只写结构化审计日志。
        pass

    def log_error(self, fmt, *args):
        """把协议层错误压成一行、去掉控制字符再写 stderr（防止日志注入）。"""
        try:
            message = fmt % args
        except Exception:
            message = str(fmt)
        clean = "".join(ch if 0x20 <= ord(ch) <= 0x7E or ord(ch) > 0x7F else "?" for ch in message)
        print("[boxkey] 协议错误：%s" % clean, file=sys.stderr)

    # 协议允许对外暴露的出错状态码（其余协议层错误统一折算成 400）。
    _ALLOWED_ERROR_CODES = frozenset({400, 401, 404, 405, 413, 500})

    def send_error(self, code, message=None, explain=None):
        """协议层错误（畸形请求行、未知方法）也返回 JSON，保持客户端解析口径一致。"""
        try:
            code = int(code)
        except (TypeError, ValueError):
            code = 400
        if code == 501 or code == 415:
            # 未知方法 → 405；不支持的媒体类型不影响处理，按 400 归口。
            code = 405 if code == 501 else 400
        if code not in self._ALLOWED_ERROR_CODES:
            code = 400
        short = message
        if not short:
            short = self.responses.get(code, ("error",))[0]
        if not getattr(self, "_responded", False):
            try:
                self._json_error(code, "%d：%s" % (code, short))
                return
            except Exception:
                pass
        # 响应已发出（或写失败）：只需保证连接关闭。
        self.close_connection = True

    # -- 请求头读取（畸形请求下 self.headers 可能根本不存在） -----------------

    def _header_values(self, name):
        headers = getattr(self, "headers", None)
        if headers is None:
            return []
        try:
            return headers.get_all(name) or []
        except (AttributeError, TypeError):
            return []

    def _request_path(self):
        return (self.path or "").split("?", 1)[0].split("#", 1)[0]

    def _client_ip(self):
        try:
            return str(self.client_address[0])
        except (IndexError, TypeError):
            return "unknown"

    def _send_json(self, status_code, payload, with_body=True, allow=None):
        # 用默认分隔符（", " / ": "），响应体与协议文档里的示例逐字符一致。
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self._responded = True
        # HTTP/0.9 请求行会让 send_response 什么都不写；这里强制按 1.1 回复，
        # 保证任何客户端都能拿到完整的 JSON 错误体而不是裸字节。
        if getattr(self, "request_version", "HTTP/1.1") == "HTTP/0.9":
            self.request_version = "HTTP/1.1"
        try:
            self.send_response(status_code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Connection", "close")
            if status_code == 401:
                self.send_header("WWW-Authenticate", 'Bearer realm="boxkey-backup"')
            if status_code == 405 and allow:
                self.send_header("Allow", allow)
            self.end_headers()
        except (BrokenPipeError, ConnectionResetError, OSError):
            # 客户端已经断开，没人收得到响应；静默收尾即可。
            self.close_connection = True
            return
        # 每个连接只处理一个请求：即使出错时正文没有读完，也不会造成连接内请求走私。
        self.close_connection = True
        if with_body:
            try:
                self.wfile.write(data)
                self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError, OSError):
                pass
        # 响应写完后再把客户端还在发的正文读掉：带着未读数据 close 会触发 TCP RST，
        # 客户端可能连 401/413 的 JSON 都收不到（OkHttp 会报 connection reset）。
        self._linger_drain()

    def _linger_drain(self, budget_seconds=30.0):
        """丢弃尚未读取的请求体，避免 close 时 RST 吃掉刚写出的错误响应。

        HTTP/1.1 客户端（OkHttp）在正文发完之前不会去读响应：若我们在它还在发 32MB 时就
        close，接收缓冲区里的未读数据会让内核发 RST，客户端可能连 401/413 的 JSON 都收不到
        （表现为「连接被重置」而不是「HTTP 401：unauthorized」）。

        因此响应写出后再把正文读掉、让连接正常关闭。只在本该被完整接收的范围内 drain
        （``<= BOXKEY_MAX_BYTES``），并带时间预算，不会为恶意超大请求无限耗带宽。
        经 Nginx（``proxy_request_buffering on``）转发时正文通常已收全，这里是瞬时完成。
        """
        if getattr(self, "_body_consumed", False) or getattr(self, "_expect_pending", False):
            return
        connection = getattr(self, "connection", None)
        rfile = getattr(self, "rfile", None)
        if connection is None or rfile is None:
            return
        remaining = self._declared_length()
        if remaining is None or remaining <= 0:
            return
        if remaining > self.config.max_bytes:
            # 已明确超限（413）：只为“让响应先到达”读一小段，绝不替攻击者读完整个大包。
            remaining = min(remaining, 256 * 1024)
            budget_seconds = min(budget_seconds, 2.0)
        deadline = time.monotonic() + budget_seconds
        try:
            old_timeout = connection.gettimeout()
        except Exception:
            old_timeout = None
        try:
            while remaining > 0:
                left = deadline - time.monotonic()
                if left <= 0:
                    break
                connection.settimeout(min(left, 1.0))
                chunk = rfile.read(min(remaining, 64 * 1024))
                if not chunk:
                    break
                remaining -= len(chunk)
        except Exception:
            pass
        finally:
            if old_timeout is not None:
                try:
                    connection.settimeout(old_timeout)
                except Exception:
                    pass

    def _json_error(self, status_code, message, with_body=True, allow=None):
        self._send_json(
            status_code,
            {"ok": False, "error": message},
            with_body=with_body,
            allow=allow,
        )

    # -- 鉴权 -------------------------------------------------------------

    def _authorized(self):
        values = self._header_values("Authorization")
        if len(values) != 1:
            # 缺失或重复：重复头会让不同中间层/后端看到不同的令牌，直接拒绝。
            return False
        parts = values[0].split(None, 1)
        if len(parts) != 2 or parts[0].lower() != "bearer":
            return False
        provided = parts[1].strip()
        try:
            return hmac.compare_digest(
                provided.encode("utf-8"), self.config.token.encode("utf-8")
            )
        except (UnicodeError, TypeError):
            return False

    def handle_expect_100(self):
        """客户端带 Expect: 100-continue 时先鉴权/限长，不合格就别让它白传 32MB。"""
        # 此刻正文还没开始发，绝不能去 drain（客户端正等 100 Continue）。
        self._expect_pending = True
        if not self._authorized():
            self._json_error(401, "unauthorized：Bearer 令牌缺失或不匹配")
            return False
        if self._content_length() is None:
            return False
        # 放行：之后正文正常到达，后续错误响应可以安全地 drain。
        self._expect_pending = False
        return super().handle_expect_100()

    # -- 路由 -------------------------------------------------------------

    def do_GET(self):
        path = self._request_path()
        if path == HEALTH_PATH:
            self._send_json(200, {"ok": True})
        elif path == self.config.upload_path:
            self._json_error(405, "method not allowed：上传端点只接受 POST", allow="POST")
        else:
            self._json_error(404, "not found：没有这个端点")

    def do_HEAD(self):
        path = self._request_path()
        if path == HEALTH_PATH:
            self._send_json(200, {"ok": True}, with_body=False)
        elif path == self.config.upload_path:
            self._json_error(
                405,
                "method not allowed：上传端点只接受 POST",
                with_body=False,
                allow="POST",
            )
        else:
            self._json_error(404, "not found：没有这个端点", with_body=False)

    def do_POST(self):
        path = self._request_path()
        if path == HEALTH_PATH:
            self._json_error(405, "method not allowed：/healthz 只接受 GET", allow="GET, HEAD")
            return
        if path != self.config.upload_path:
            self._json_error(404, "not found：没有这个端点")
            return
        try:
            self._handle_upload()
        except Exception as exc:  # 兜底：绝不让异常直接冒到 socketserver 里变成空响应
            traceback.print_exc(file=sys.stderr)
            if not getattr(self, "_responded", False):
                try:
                    self._json_error(500, "internal server error：%s" % type(exc).__name__)
                except Exception:
                    pass

    def do_CONNECT(self):
        # 代理式 CONNECT 在备份端点上没有合法用途
        self._reject_method()

    def do_TRACE(self):
        self._reject_method()

    def do_PUT(self):
        self._reject_method()

    def do_DELETE(self):
        self._reject_method()

    def do_PATCH(self):
        self._reject_method()

    def do_OPTIONS(self):
        self._reject_method()

    def _reject_method(self):
        self._json_error(
            405,
            "method not allowed：仅支持 POST %s 与 GET %s"
            % (self.config.upload_path, HEALTH_PATH),
            allow="GET, HEAD, POST",
        )

    # -- 上传主流程 -------------------------------------------------------

    def _handle_upload(self):
        ip = self._client_ip()

        if not self._authorized():
            # 鉴权失败不写 upload.log（未认证的请求可以无限重放，写盘就等于给了对方一个
            # 撑爆磁盘的开关）；只在 stderr 留一行，便于发现有人在探测。
            print(
                "[boxkey] 拒绝未授权上传请求（ip=%s）" % ip,
                file=sys.stderr,
                flush=True,
            )
            self._json_error(401, "unauthorized：Bearer 令牌缺失或不匹配")
            return

        length = self._content_length()
        if length is None:
            return

        requested, filename_error = self._requested_filename()
        if filename_error is not None:
            _append_audit(
                self.config, ip, self._safe_audit_name(), 0, "", "rejected"
            )
            self._json_error(400, filename_error)
            return

        if length == 0:
            empty_digest = hashlib.sha256(b"").hexdigest()
            _append_audit(self.config, ip, requested, 0, empty_digest, "rejected")
            self._json_error(400, "请求体为空，缺少备份信封")
            return

        body = self._read_body(length)
        if body is None:
            return

        digest = hashlib.sha256(body).hexdigest()
        problem = _validate_envelope(body)
        if problem is not None:
            _append_audit(self.config, ip, requested, len(body), digest, "rejected")
            self._json_error(400, problem)
            return

        try:
            saved_name = _store(self.config.backup_dir, body, requested)
        except Exception as exc:
            traceback.print_exc(file=sys.stderr)
            _append_audit(self.config, ip, requested, len(body), digest, "error")
            self._json_error(500, "服务器保存备份失败，请稍后重试（%s）" % type(exc).__name__)
            return

        _append_audit(self.config, ip, saved_name, len(body), digest, "ok")
        print(
            "[boxkey] 已保存 %s（%d 字节，sha256=%s，ip=%s）"
            % (saved_name, len(body), digest, ip),
            flush=True,
        )
        self._send_json(
            200,
            {
                "ok": True,
                "file": saved_name,
                "sha256": digest,
                "bytes": len(body),
            },
        )

    def _safe_audit_name(self):
        """审计日志里能安全记录的文件名：不合法时记 ``<invalid>`` 或截断后的可打印形式。"""
        values = self._header_values("X-BoxKey-Filename")
        if not values:
            return "<none>"
        if len(values) != 1:
            return "<duplicate>"
        name = values[0]
        if FILENAME_RE.fullmatch(name):
            return name
        # 非法名字不可信：只保留可打印 ASCII 并截断，避免日志注入与超长行。
        cleaned = "".join(
            ch if 0x20 <= ord(ch) <= 0x7E and ch not in '\\"' else "?"
            for ch in name[:200]
        )
        return "<invalid:%s>" % cleaned

    def _declared_length(self):
        """解析单一 Content-Length；缺失/重复/非法都返回 None。"""
        values = self._header_values("Content-Length")
        if len(values) != 1:
            return None
        raw = values[0].strip()
        if not re.fullmatch(r"[0-9]{1,20}", raw):
            return None
        return int(raw)

    def _content_length(self):
        """读取并校验 Content-Length；不合法时已写好 413 响应并返回 None。"""
        if self._header_values("Transfer-Encoding"):
            self._json_error(413, "不支持 Transfer-Encoding（分块传输），请使用 Content-Length")
            return None

        values = self._header_values("Content-Length")
        if not values:
            self._json_error(413, "缺少 Content-Length，拒绝接收请求体")
            return None
        if len(values) > 1:
            self._json_error(413, "Content-Length 重复，拒绝请求")
            return None

        length = self._declared_length()
        if length is None:
            self._json_error(413, "Content-Length 非法（必须为非负十进制整数）")
            return None

        if length > self.config.max_bytes:
            self._json_error(
                413,
                "请求体过大：%d 字节，超过上限 %d 字节（%.1f MiB）"
                % (length, self.config.max_bytes, self.config.max_bytes / 1024.0 / 1024.0),
            )
            return None
        return length

    def _requested_filename(self):
        """返回 (文件名, 错误文案)。头缺失时自动生成，头存在但不合法则报错。"""
        values = self._header_values("X-BoxKey-Filename")
        if not values:
            return _auto_filename(), None
        if len(values) != 1:
            return None, "X-BoxKey-Filename 重复，拒绝请求"

        # HTTP 头解析已去掉首尾空白；这里不做任何路径归一化，只做白名单匹配。
        name = values[0].strip()
        if not name:
            return None, "X-BoxKey-Filename 为空"
        if "\x00" in name or "/" in name or "\\" in name or ".." in name:
            return None, "文件名包含非法字符（不允许 / \\\\、.. 或空字节）"
        if not FILENAME_RE.fullmatch(name):
            return (
                None,
                "文件名不合法：主体只允许 A-Z a-z 0-9 . _ -（1-120 个字符），"
                "且必须以 .boxkey 结尾",
            )
        return name, None

    def _read_body(self, length):
        """按 Content-Length 精确读满；失败时已写响应并返回 None。

        边读边扩容（每次最多 256 KiB），而不是一开始就按声明的长度分配：
        一个只发请求头、声明 40MB 却不发正文的客户端因此不会立刻占住 40MB 内存。
        """
        buffer = bytearray()
        remaining = length
        try:
            while remaining > 0:
                chunk = self.rfile.read(min(remaining, 256 * 1024))
                if not chunk:
                    break
                buffer.extend(chunk)
                remaining -= len(chunk)
        except (OSError, ValueError):
            self._json_error(400, "读取请求体失败或连接中断")
            return None
        self._body_consumed = True
        if len(buffer) != length:
            self._json_error(400, "请求体不完整（Content-Length 与实际字节数不符）")
            return None
        return buffer


# ---------------------------------------------------------------------------
# 入口
# ---------------------------------------------------------------------------


def _configure_stdout():
    """保证中文日志在任意 locale / Windows 控制台下都不会 UnicodeEncodeError。"""
    for stream in (sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is None:
            continue
        try:
            reconfigure(encoding="utf-8", errors="replace")
        except (ValueError, OSError):
            pass


def main():
    _configure_stdout()
    config = _load_config()

    try:
        httpd = BackupHTTPServer(
            (config.host, config.port), BoxKeyBackupHandler, config
        )
    except OSError as exc:
        _config_error("无法绑定 %s:%d：%s" % (config.host, config.port, exc))

    print("[boxkey] BoxKey 加密备份接收端已启动")
    print("[boxkey] 监听地址：%s:%d" % (config.host, config.port))
    print("[boxkey] 上传端点：POST %s" % config.upload_path)
    print("[boxkey] 健康检查：GET %s" % HEALTH_PATH)
    print("[boxkey] 备份目录：%s" % config.backup_dir)
    print(
        "[boxkey] 请求体上限：%d 字节（%.1f MiB）"
        % (config.max_bytes, config.max_bytes / 1024.0 / 1024.0)
    )
    print("[boxkey] Bearer 令牌：已配置（%d 个字符）" % len(config.token))
    if config.host not in ("127.0.0.1", "::1", "localhost"):
        print(
            "[boxkey] 提示：当前监听 %s，请务必置于 HTTPS 反向代理之后，"
            "不要把 8799 端口直接暴露到公网。" % config.host
        )
    sys.stdout.flush()

    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[boxkey] 收到中断，正在停止…")
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
