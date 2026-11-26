#!/usr/bin/env bash
# Rebuild current source into local images and recreate only the app services.
set -euo pipefail

cd "$(dirname "$0")"

SERVICES=("backend" "llm-proxy" "nginx")
RESTART_SERVICES=("backend" "llm-proxy" "nginx")
BUILD_RUNTIME=0
RUNTIME_ONLY=0
SERVICE_SELECTION=0
ALL_SERVICES=0
NO_CACHE=()
PULL=()

usage() {
  cat <<'EOF'
Usage: ./rebuild.sh [all|backend|llm-proxy|frontend|runtime] [--with-runtime|--skip-runtime] [--no-cache] [--pull]

  (no option)       Rebuild backend + llm-proxy + nginx; recreate these app services
  backend           Rebuild/recreate backend only
  llm-proxy         Rebuild/recreate llm-proxy only
  frontend          Rebuild/recreate the nginx frontend only
  runtime           Build only the DSH runtime image; do not restart services
  all               Rebuild app images + DSH runtime; recreate app services only
  --with-runtime    Also rebuild the DSH runtime for the selected app build
  --skip-runtime    Skip runtime even with "all"
  --no-cache        Disable Docker build cache
  --pull            Pull newer Dockerfile base images during build; omit for offline builds

Examples:
  ./rebuild.sh
  ./rebuild.sh backend --with-runtime
  ./rebuild.sh all --no-cache
  ./rebuild.sh runtime
EOF
}

for arg in "$@"; do
  case "$arg" in
    all)
      SERVICES=("backend" "llm-proxy" "nginx")
      RESTART_SERVICES=("backend" "llm-proxy" "nginx")
      SERVICE_SELECTION=0
      ALL_SERVICES=1
      RUNTIME_ONLY=0
      BUILD_RUNTIME=1
      ;;
    backend|llm-proxy|frontend)
      if [[ "$SERVICE_SELECTION" -eq 0 && "$ALL_SERVICES" -eq 0 ]]; then
        SERVICES=()
        SERVICE_SELECTION=1
      fi
      if [[ "$arg" == "frontend" ]]; then
        SERVICES+=("nginx")
      else
        SERVICES+=("$arg")
      fi
      RESTART_SERVICES=("${SERVICES[@]}")
      RUNTIME_ONLY=0
      ;;
    runtime)
      BUILD_RUNTIME=1
      if [[ "$SERVICE_SELECTION" -eq 0 && "$ALL_SERVICES" -eq 0 ]]; then
        SERVICES=()
        RESTART_SERVICES=()
        RUNTIME_ONLY=1
      fi
      ;;
    --with-runtime)
      BUILD_RUNTIME=1
      ;;
    --skip-runtime)
      BUILD_RUNTIME=0
      ;;
    --no-cache)
      NO_CACHE=(--no-cache)
      ;;
    --pull)
      PULL=(--pull)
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
command -v docker >/dev/null 2>&1 || {
  echo "[ERROR] docker CLI was not found in PATH." >&2
  exit 1
}
docker info >/dev/null 2>&1 || {
  echo "[ERROR] Docker daemon is not running or not reachable." >&2
  exit 1
}
docker compose version >/dev/null 2>&1 || {
  echo "[ERROR] Docker Compose V2 is required." >&2
  exit 1
}
[[ -f .env ]] || {
  echo "[ERROR] docker/.env is missing; copy .env.example and configure it." >&2
  exit 1
}
docker compose config --quiet || {
  echo "[ERROR] Compose configuration is invalid. Check docker/.env." >&2
  exit 1
}

RUNTIME_IMAGE="$(awk -F= '/^[[:space:]]*DSH_RUNTIME_IMAGE[[:space:]]*=/{gsub(/[[:space:]"]/, "", $2); print $2}' .env | tail -n1 || true)"
RUNTIME_IMAGE="${RUNTIME_IMAGE:-dsh-runtime:0.2.2-rc.1}"

if [[ "$BUILD_RUNTIME" -eq 1 ]]; then
  echo
  echo "[1/4] Building DSH runtime image ${RUNTIME_IMAGE}..."
  docker build "${NO_CACHE[@]}" "${PULL[@]}" -t "$RUNTIME_IMAGE" ../runtime
fi

if [[ "$RUNTIME_ONLY" -eq 1 ]]; then
  echo
  echo "[DONE] Runtime image built: ${RUNTIME_IMAGE}"
  echo "       Running services were not restarted."
  exit 0
fi

echo
echo "[2/4] Building app images: ${SERVICES[*]}"
docker compose build "${NO_CACHE[@]}" "${PULL[@]}" "${SERVICES[@]}"

echo
echo "[3/4] Recreating only app services from local images (no build/pull): ${RESTART_SERVICES[*]}"
docker compose up -d --no-build --pull never --force-recreate "${RESTART_SERVICES[@]}"

PORT="$(awk -F= '/^[[:space:]]*HTTP_PORT[[:space:]]*=/{gsub(/[[:space:]"]/, "", $2); print $2}' .env | tail -n1 || true)"
PORT="${PORT:-80}"
BASE="http://localhost"
if [[ "$PORT" != "80" ]]; then
  BASE="http://localhost:${PORT}"
fi

echo
echo "[4/4] Waiting for app health at ${BASE}/api/health ..."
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
    echo "[ERROR] App did not report healthy within 120 seconds." >&2
    docker compose logs --tail=100 "${RESTART_SERVICES[@]}" >&2
    exit 1
  fi
  curl -fsS --max-time 5 "${BASE}/" >/dev/null || {
    echo "[ERROR] Frontend did not respond at ${BASE}/" >&2
    docker compose logs --tail=100 nginx >&2
    exit 1
  }
else
  echo "[WARN] curl not found; skipped HTTP health checks."
fi

echo
echo "[INFO] Running app services:"
docker compose ps "${RESTART_SERVICES[@]}"
echo
echo "[INFO] Images:"
docker compose images "${RESTART_SERVICES[@]}"
echo
echo "[DONE] Rebuild and restart completed."
echo "       App:   ${BASE}/"
echo "       Admin: ${BASE}/admin"
