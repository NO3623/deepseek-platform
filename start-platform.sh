#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$SCRIPT_DIR"
DOCKER_DIR="$ROOT_DIR/docker"
ENV_FILE="$DOCKER_DIR/.env"
ENV_EXAMPLE="$DOCKER_DIR/.env.example"
LOG_DIR="$ROOT_DIR/logs"
BUILD=0

usage() {
  cat <<'EOF'
用法: ./start-platform.sh [--build]

  --build   启动前重新构建镜像
  --help    显示帮助
EOF
}

for arg in "$@"; do
  case "$arg" in
    --build) BUILD=1 ;;
    --help|-h) usage; exit 0 ;;
    *) echo "未知参数: $arg"; usage; exit 1 ;;
  esac
done

info() { printf '%s\n' "$*"; }
warn() { printf '[WARN] %s\n' "$*"; }
fail() { printf '\n[FAILED] %s\n' "$*" >&2; exit 1; }

echo
echo "============================================================"
echo "  DeepSeek 数据加工平台 - 一键启动"
echo "============================================================"
echo

command -v docker >/dev/null 2>&1 || fail "未找到 docker 命令，请先安装 Docker。"
docker compose version >/dev/null 2>&1 || fail "需要 Docker Compose v2（docker compose 命令）。"

if [ ! -f "$ENV_FILE" ]; then
  if [ -f "$ENV_EXAMPLE" ]; then
    cp "$ENV_EXAMPLE" "$ENV_FILE"
    fail "已生成 docker/.env，请填写 DEEPSEEK_API_KEY、PLATFORM_ADMIN_TOKEN 等配置后重新运行。"
  fi
  fail "缺少 docker/.env 配置文件。"
fi

read_env() {
  local key="$1"
  local fallback="$2"
  local value
  value="$(grep -E "^${key}=" "$ENV_FILE" | tail -n 1 | cut -d= -f2- | tr -d '\r' || true)"
  value="${value%\"}"
  value="${value#\"}"
  printf '%s' "${value:-$fallback}"
}

HTTP_PORT="$(read_env HTTP_PORT 8088)"
LLM_UPSTREAM="$(read_env LLM_UPSTREAM "")"

mkdir -p "$LOG_DIR"

ensure_docker() {
  if docker info >/dev/null 2>&1; then
    info "[OK] Docker 引擎已运行"
    return 0
  fi

  info "[INFO] Docker 引擎未运行，尝试启动..."
  case "$(uname -s)" in
    Darwin)
      open -a Docker >/dev/null 2>&1 || true
      ;;
    Linux)
      if [ "$(id -u)" -eq 0 ] && command -v systemctl >/dev/null 2>&1; then
        systemctl start docker >/dev/null 2>&1 || true
      elif command -v sudo >/dev/null 2>&1 && command -v systemctl >/dev/null 2>&1; then
        sudo systemctl start docker >/dev/null 2>&1 || true
      fi
      ;;
  esac

  local i
  for i in $(seq 1 90); do
    if docker info >/dev/null 2>&1; then
      info "[OK] Docker 引擎已就绪"
      return 0
    fi
    sleep 2
  done
  fail "Docker 引擎启动超时，请手动启动 Docker 后重试。"
}

is_port_open() {
  if command -v ss >/dev/null 2>&1; then
    ss -ltn 2>/dev/null | grep -qE '[:.]9099[[:space:]]'
  elif command -v lsof >/dev/null 2>&1; then
    lsof -nP -iTCP:9099 -sTCP:LISTEN >/dev/null 2>&1
  else
    (exec 3<>/dev/tcp/127.0.0.1/9099) >/dev/null 2>&1
  fi
}

ensure_mock() {
  if is_port_open; then
    info "[OK] mock LLM 已在运行（9099）"
    return 0
  fi

  if ! command -v node >/dev/null 2>&1; then
    warn "未找到 node，无法启动 mock LLM；真实模型配置不受影响。"
    return 0
  fi

  info "[INFO] 启动 mock LLM（9099）..."
  if command -v nohup >/dev/null 2>&1; then
    nohup node "$ROOT_DIR/scripts/mock-llm.js" >>"$LOG_DIR/mock-llm.log" 2>&1 &
  else
    node "$ROOT_DIR/scripts/mock-llm.js" >>"$LOG_DIR/mock-llm.log" 2>&1 &
  fi
  echo $! >"$LOG_DIR/mock-llm.pid"

  local i
  for i in $(seq 1 10); do
    sleep 1
    if is_port_open; then
      info "[OK] mock LLM 已启动（9099）"
      return 0
    fi
  done
  warn "mock LLM 未监听 9099，请查看 $LOG_DIR/mock-llm.log"
}

ensure_docker

case "$LLM_UPSTREAM" in
  *host.docker.internal:9099*|*127.0.0.1:9099*|*localhost:9099*)
    ensure_mock
    ;;
  *)
    info "[INFO] LLM_UPSTREAM 未指向本机 mock，跳过 mock LLM。"
    ;;
esac

cd "$DOCKER_DIR"

if [ "$BUILD" -eq 1 ]; then
  info ""
  info "[INFO] 重新构建镜像，可能需要几分钟..."
  docker compose --env-file .env build || fail "镜像构建失败。"
fi

info ""
info "[INFO] 启动平台容器..."
docker compose --env-file .env up -d || fail "docker compose up 失败。"

http_get() {
  if command -v curl >/dev/null 2>&1; then
    curl -fsS --max-time 3 "$1"
  elif command -v wget >/dev/null 2>&1; then
    wget -qO- --timeout=3 "$1"
  else
    return 1
  fi
}

if ! command -v curl >/dev/null 2>&1 && ! command -v wget >/dev/null 2>&1; then
  fail "需要 curl 或 wget 进行健康检查。"
fi

health_ok() {
  http_get "http://127.0.0.1:${HTTP_PORT}/api/health" 2>/dev/null | grep -q '"ok"'
}

info ""
info "[INFO] 等待后端健康检查..."
healthy=0
for i in $(seq 1 60); do
  if health_ok; then
    healthy=1
    break
  fi
  sleep 2
done
if [ "$healthy" -ne 1 ]; then
  fail "健康检查超时，请执行 docker compose logs backend 查看日志。"
fi

echo
echo "============================================================"
echo "  [OK] 平台已启动"
echo "============================================================"
echo "  工作台:   http://localhost:${HTTP_PORT}/  (先打开 /u/<token> 专属链接)"
echo "  管理后台: http://localhost:${HTTP_PORT}/admin"
echo "  管理令牌: docker/.env 中的 PLATFORM_ADMIN_TOKEN"
echo "  mock日志: ${LOG_DIR}/mock-llm.log"
echo
docker compose --env-file .env ps
echo
