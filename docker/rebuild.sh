#!/usr/bin/env bash
# Rebuild the Docker images for this platform and recreate the containers.
# Docker images are immutable snapshots: changing source code on the host does
# not affect a running container until the image is rebuilt.
set -euo pipefail

cd "$(dirname "$0")"

SERVICES=("backend" "llm-proxy" "nginx")
NO_CACHE=()
BUILD_RUNTIME=1

usage() {
  cat <<'EOF'
Usage: ./rebuild.sh [all|backend|llm-proxy|frontend] [--no-cache] [--skip-runtime]

  (no option)   Rebuild DSH runtime + backend + llm-proxy + nginx
  backend       Rebuild DSH runtime + backend, then recreate containers
  llm-proxy     Rebuild only the llm-proxy image
  frontend      Rebuild only the nginx/frontend image
  all           Rebuild DSH runtime and every buildable service
  --skip-runtime Skip the DSH runtime image rebuild
  --no-cache    Disable Docker build cache

Examples:
  ./rebuild.sh
  ./rebuild.sh frontend
  ./rebuild.sh all --no-cache
EOF
}

for arg in "$@"; do
  case "$arg" in
    all)
      SERVICES=()
      BUILD_RUNTIME=1
      ;;
    backend)
      SERVICES=("backend")
      BUILD_RUNTIME=1
      ;;
    llm-proxy)
      SERVICES=("llm-proxy")
      BUILD_RUNTIME=0
      ;;
    frontend)
      SERVICES=("nginx")
      BUILD_RUNTIME=0
      ;;
    --skip-runtime)
      BUILD_RUNTIME=0
      ;;
    --no-cache|nocache)
      NO_CACHE=(--no-cache)
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "[ERROR] Unknown argument: $arg" >&2
      usage >&2
      exit 2
      ;;
  esac
done

echo "[INFO] Working directory: $(pwd)"

if ! command -v docker >/dev/null 2>&1; then
  echo "[ERROR] docker CLI was not found in PATH." >&2
  exit 1
fi

if ! docker info >/dev/null 2>&1; then
  echo "[ERROR] Docker daemon is not running or not reachable." >&2
  echo "        Start Docker Desktop (or the docker service) and retry." >&2
  exit 1
fi

if docker compose version >/dev/null 2>&1; then
  COMPOSE=(docker compose)
elif command -v docker-compose >/dev/null 2>&1; then
  COMPOSE=(docker-compose)
else
  echo "[ERROR] Neither 'docker compose' nor 'docker-compose' is available." >&2
  exit 1
fi

if [[ ! -f .env ]]; then
  echo "[ERROR] docker/.env is missing." >&2
  echo "        Create it with DB_*, PLATFORM_ADMIN_TOKEN, PROXY_SIGNING_SECRET, LLM_API_KEY and HTTP_PORT." >&2
  exit 1
fi

if [[ "$BUILD_RUNTIME" -eq 1 ]]; then
  echo
  echo "[1/4] Building DSH runtime image..."
  docker build "${NO_CACHE[@]}" -t dsh-runtime:0.2.2-rc.1 ../runtime
fi

echo
echo "[2/4] Building Docker service images..."
if [[ ${#SERVICES[@]} -eq 0 ]]; then
  "${COMPOSE[@]}" build ${NO_CACHE[@]+"${NO_CACHE[@]}"}
else
  "${COMPOSE[@]}" build ${NO_CACHE[@]+"${NO_CACHE[@]}"} "${SERVICES[@]}"
fi

echo
echo "[3/4] Recreating containers..."
"${COMPOSE[@]}" up -d --remove-orphans

PORT="$(awk -F= '/^[[:space:]]*HTTP_PORT[[:space:]]*=/{gsub(/[[:space:]]/, "", $2); print $2}' .env | tail -n1 || true)"
PORT="${PORT:-80}"
BASE="http://localhost"
if [[ "$PORT" != "80" ]]; then
  BASE="http://localhost:${PORT}"
fi

echo
echo "[4/4] Waiting for backend health at ${BASE}/api/health ..."
if command -v curl >/dev/null 2>&1; then
  HEALTHY=0
  for _ in $(seq 1 40); do
    if curl -fsS --max-time 3 "${BASE}/api/health" >/dev/null 2>&1; then
      HEALTHY=1
      break
    fi
    sleep 3
  done
  if [[ "$HEALTHY" -ne 1 ]]; then
    echo "[WARN] Backend did not report healthy within 120 seconds." >&2
    echo "       Inspect logs with: ${COMPOSE[*]} logs --tail=100 backend" >&2
  fi
else
  echo "[WARN] curl not found; skipping the health check."
fi

echo
echo "[INFO] Checking the page title baked into the nginx image..."
NGINX_ID="$("${COMPOSE[@]}" ps -q nginx 2>/dev/null || true)"
if [[ -n "$NGINX_ID" ]]; then
  TITLE="$(docker exec "$NGINX_ID" sh -c "grep -o '<title>[^<]*</title>' /usr/share/nginx/html/index.html" 2>/dev/null | head -n1 || true)"
  if [[ -n "$TITLE" ]]; then
    echo "[INFO] Container title: $TITLE"
    if [[ "$TITLE" != *"AI-powered"* ]]; then
      echo "[WARN] The image does not contain the latest frontend build." >&2
      echo "       Re-run with --no-cache or check the nginx build context." >&2
    fi
  else
    echo "[WARN] Could not read index.html from the nginx container." >&2
  fi
else
  echo "[WARN] nginx container is not running; title check skipped." >&2
fi

echo
echo "[DONE] Rebuild finished."
echo "       App:   ${BASE}/"
echo "       Admin: ${BASE}/admin"
echo "       Use Ctrl+F5 in the browser to bypass previously cached assets."
