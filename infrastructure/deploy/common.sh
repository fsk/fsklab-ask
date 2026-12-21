#!/usr/bin/env bash
# Shared helpers for production deployment scripts. Intended to be sourced.

fail() {
  echo "HATA: $*" >&2
  exit 1
}

log() {
  echo "==> $*"
}

configure_rootless_docker() {
  export XDG_RUNTIME_DIR="/run/user/$(id -u)"
  export DOCKER_CONTEXT=rootless
  unset DOCKER_HOST || true

  local current_user
  current_user="$(id -un)"
  if [ "$current_user" != "deploy" ]; then
    fail "Dağıtım deploy kullanıcısıyla çalışmalıdır. Mevcut kullanıcı: ${current_user}."
  fi
  if [ "$(id -u)" != "1001" ]; then
    fail "deploy kullanıcısının UID değeri 1001 olmalıdır. Mevcut UID: $(id -u)."
  fi

  local socket="${XDG_RUNTIME_DIR}/docker.sock"
  if [ ! -S "$socket" ]; then
    fail "Rootless Docker soketi bulunamadı: ${socket}. Rootful Docker kullanılmayacak."
  fi

  if ! command -v docker >/dev/null 2>&1; then
    fail "docker komutu bulunamadı."
  fi

  if ! docker context inspect rootless >/dev/null 2>&1; then
    fail "Docker rootless context'i bulunamadı. Rootful Docker kullanılmayacak."
  fi

  local endpoint
  endpoint="$(docker context inspect rootless --format '{{.Endpoints.docker.Host}}' 2>/dev/null || true)"
  if [ "$endpoint" != "unix://${socket}" ]; then
    fail "rootless context beklenen kullanıcı soketine bağlı değil. Beklenen: unix://${socket}, bulunan: ${endpoint:-yok}."
  fi

  if ! docker --context rootless info >/dev/null 2>&1; then
    fail "Rootless Docker daemon'a erişilemiyor."
  fi

  if ! docker --context rootless compose version >/dev/null 2>&1; then
    fail "Docker Compose kullanılamıyor."
  fi

  local security
  security="$(docker --context rootless info --format '{{json .SecurityOptions}}' 2>/dev/null || true)"
  case "$security" in
    *rootless*) ;;
    *) fail "Docker rootless modda çalışmıyor. SecurityOptions: ${security:-bilinmiyor}." ;;
  esac

  log "Rootless Docker doğrulandı: kullanıcı=${current_user}, soket=${socket}, context=rootless."
}

compose() {
  docker --context rootless compose -p ask "$@"
}

# Reads one value from a dotenv file and decodes the double-quoted form written by the workflow.
read_env_value() {
  local file="$1"
  local key="$2"
  python3 - "$file" "$key" <<'PY'
import sys

path, key = sys.argv[1], sys.argv[2]
value = None
try:
    with open(path, encoding="utf-8") as handle:
        for line in handle:
            line = line.rstrip("\n")
            if line.startswith(key + "="):
                value = line[len(key) + 1:]
except FileNotFoundError:
    sys.exit(0)

if value is None:
    sys.exit(0)

if len(value) >= 2 and value[0] == '"' and value[-1] == '"':
    inner = value[1:-1]
    out = []
    i = 0
    while i < len(inner):
        ch = inner[i]
        if ch == "\\" and i + 1 < len(inner) and inner[i + 1] in '\\"$':
            out.append(inner[i + 1])
            i += 2
            continue
        out.append(ch)
        i += 1
    value = "".join(out)
elif len(value) >= 2 and value[0] == "'" and value[-1] == "'":
    value = value[1:-1]

sys.stdout.write(value)
PY
}

json_status_is_up() {
  local body="$1"
  if command -v jq >/dev/null 2>&1; then
    printf '%s' "$body" | jq -e 'type == "object" and .status == "UP"' >/dev/null 2>&1
    return
  fi
  printf '%s' "$body" | python3 -c 'import json,sys
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(1)
sys.exit(0 if isinstance(data, dict) and data.get("status") == "UP" else 1)'
}

json_is_object() {
  local body="$1"
  if command -v jq >/dev/null 2>&1; then
    printf '%s' "$body" | jq -e 'type == "object"' >/dev/null 2>&1
    return
  fi
  printf '%s' "$body" | python3 -c 'import json,sys
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(1)
sys.exit(0 if isinstance(data, dict) else 1)'
}

check_application_health() {
  local base_url="$1"
  local attempts="${2:-30}"
  local body_file headers_file status content_type body
  body_file="$(mktemp)"
  headers_file="$(mktemp)"

  local attempt
  for attempt in $(seq 1 "$attempts"); do
    status="$(curl -sS --connect-timeout 3 --max-time 10 -D "$headers_file" -o "$body_file" \
      -H 'Accept: application/json' "${base_url}/actuator/health" -w '%{http_code}' 2>/dev/null || true)"
    content_type="$(awk 'tolower($0) ~ /^content-type:/ {sub(/^[^:]*:[ \t]*/, ""); sub(/\r$/, ""); print; exit}' "$headers_file")"
    body="$(cat "$body_file")"

    if [ "$status" = "200" ] && [[ "$content_type" == *json* ]] && json_status_is_up "$body"; then
      if check_frontend "$base_url" && check_api "$base_url"; then
        rm -f "$body_file" "$headers_file"
        echo "Sağlık kontrolü başarılı: ${base_url}/actuator/health HTTP 200, JSON status=UP."
        return 0
      fi
    fi

    echo "Sağlık kontrolü bekleniyor (${attempt}/${attempts}): HTTP ${status:-yok}, Content-Type: ${content_type:-yok}."
    sleep 5
  done

  echo "Sağlık kontrolü başarısız: ${base_url}/actuator/health" >&2
  echo "Son HTTP durumu: ${status:-yok}; Content-Type: ${content_type:-yok}" >&2
  if [[ "$content_type" == *html* ]] || printf '%s' "$body" | grep -qi '<html\|<!doctype'; then
    echo "Yanıt JSON yerine HTML döndü. Bu yanıt backend sağlık kontrolü olarak kabul edilmez." >&2
  else
    printf 'Yanıtın ilk 200 karakteri: %.200s\n' "$body" >&2
  fi
  rm -f "$body_file" "$headers_file"
  return 1
}

check_frontend() {
  local base_url="$1"
  local body_file headers_file status content_type
  body_file="$(mktemp)"
  headers_file="$(mktemp)"
  status="$(curl -sS --connect-timeout 3 --max-time 10 -D "$headers_file" -o "$body_file" \
    -H 'Accept: text/html' "${base_url}/" -w '%{http_code}' 2>/dev/null || true)"
  content_type="$(awk 'tolower($0) ~ /^content-type:/ {sub(/^[^:]*:[ \t]*/, ""); sub(/\r$/, ""); print; exit}' "$headers_file")"
  if [ "$status" = "200" ] && [[ "$content_type" == *text/html* ]] \
    && grep -q '<div id="root"></div>' "$body_file" \
    && grep -q '<title>Ask' "$body_file"; then
    local route_status
    route_status="$(curl -sS --connect-timeout 3 --max-time 10 -o /dev/null -H 'Accept: text/html' \
      "${base_url}/giris" -w '%{http_code}' 2>/dev/null || true)"
    rm -f "$body_file" "$headers_file"
    if [ "$route_status" = "200" ]; then
      echo "Frontend kontrolü başarılı: / ve /giris HTML olarak sunuluyor."
      return 0
    fi
    echo "Frontend SPA rotası /giris HTTP ${route_status:-yok} döndürdü." >&2
    return 1
  fi
  echo "Frontend kontrolü başarısız: / HTTP ${status:-yok}, Content-Type: ${content_type:-yok}." >&2
  rm -f "$body_file" "$headers_file"
  return 1
}

check_api() {
  local base_url="$1"
  local body status
  body="$(curl -sS --connect-timeout 3 --max-time 10 -H 'Accept: application/json' \
    "${base_url}/api/config" -w '\n%{http_code}' 2>/dev/null || true)"
  status="${body##*$'\n'}"
  body="${body%$'\n'*}"
  if [ "$status" = "200" ] && json_is_object "$body"; then
    echo "API kontrolü başarılı: /api/config HTTP 200 ve JSON döndürdü."
    return 0
  fi
  echo "API kontrolü başarısız: /api/config HTTP ${status:-yok}." >&2
  return 1
}

print_diagnostics() {
  local release_dir="$1"
  local env_file="$2"
  echo "--- docker compose ps ---" >&2
  compose --env-file "$env_file" -f "$release_dir/docker-compose.yml" ps >&2 || true
  echo "--- son günlükler (backend, nginx, postgres) ---" >&2
  compose --env-file "$env_file" -f "$release_dir/docker-compose.yml" logs --no-color --tail=80 backend nginx postgres >&2 || true
}

migrations_signature() {
  local dir="$1/backend/src/main/resources/db/migration"
  if [ ! -d "$dir" ]; then
    echo "missing"
    return
  fi
  (cd "$dir" && find . -type f -name '*.sql' -print | LC_ALL=C sort | while IFS= read -r file; do
    sha256sum "$file"
  done) | sha256sum | awk '{print $1}'
}
