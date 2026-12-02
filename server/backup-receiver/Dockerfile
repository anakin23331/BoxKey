# BoxKey 自建加密备份接收端 —— 最小镜像，零第三方 Python 依赖
#
# 构建：docker build -t boxkey-backup-receiver:latest .
# 运行：见 docker-compose.yml / README.md（默认只应通过 HTTPS 反向代理对外）

FROM python:3.12-alpine

# 不在镜像里缓存 .pyc，也不写任何字节码到只读层
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    BOXKEY_HOST=0.0.0.0 \
    BOXKEY_PORT=8799 \
    BOXKEY_BACKUP_DIR=/data/backups

# 固定 UID/GID，便于把宿主机 bind mount 目录的属主对齐（见 README）
RUN addgroup -S -g 10001 boxkey \
    && adduser -S -D -H -u 10001 -G boxkey boxkey \
    && mkdir -p /data/backups \
    && chown -R boxkey:boxkey /data \
    && chmod 700 /data/backups

WORKDIR /app

COPY --chown=root:root server.py /app/server.py
RUN chmod 0555 /app/server.py

USER boxkey:boxkey

EXPOSE 8799

VOLUME ["/data/backups"]

# 只打 /healthz，不依赖 curl（alpine 基础镜像里没有）；端口跟随 BOXKEY_PORT
HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD ["python", "-c", "import os,sys,urllib.request; p=os.environ.get('BOXKEY_PORT','8799'); sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:'+p+'/healthz', timeout=3).status == 200 else 1)"]

ENTRYPOINT ["python", "/app/server.py"]
