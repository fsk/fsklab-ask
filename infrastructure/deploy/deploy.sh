#!/usr/bin/env bash
# Runs on the production server as the deploy user.
# Required environment: DEPLOY_PATH, RELEASE_ID, RELEASE_SHA, INCOMING_DIR
set -euo pipefail
set +x

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

: "${DEPLOY_PATH:?DEPLOY_PATH gerekli}"
: "${RELEASE_ID:?RELEASE_ID gerekli}"
: "${RELEASE_SHA:?RELEASE_SHA gerekli}"
: "${INCOMING_DIR:?INCOMING_DIR gerekli}"

case "$DEPLOY_PATH" in
  /opt/fsklab/ask) ;;
  *) fail "DEPLOY_PATH /opt/fsklab/ask olmalıdır. Gelen değer: ${DEPLOY_PATH}" ;;
esac
[[ "$RELEASE_ID" =~ ^[0-9a-f]{40}-[0-9]+-[0-9]+$ ]] || fail "Geçersiz sürüm kimliği."
[[ "$RELEASE_SHA" =~ ^[0-9a-f]{40}$ ]] || fail "Geçersiz commit SHA."
case "$INCOMING_DIR" in
  "$DEPLOY_PATH"/incoming/*) ;;
  *) fail "Geçersiz yükleme dizini." ;;
esac

configure_rootless_docker
command -v python3 >/dev/null 2>&1 || fail "python3 bulunamadı."
command -v curl >/dev/null 2>&1 || fail "curl bulunamadı."

cd "$DEPLOY_PATH"
umask 077

RELEASES_DIR="$DEPLOY_PATH/releases"
NEW_RELEASE="$RELEASES_DIR/$RELEASE_ID"
ARCHIVE="$INCOMING_DIR/source.tar.gz"
INCOMING_ENV="$INCOMING_DIR/.env.incoming"
ACTIVE_ENV="$DEPLOY_PATH/.env"
IMAGE_TAG="$RELEASE_ID"

cleanup_incoming() {
  rm -rf "$INCOMING_DIR"
}
trap cleanup_incoming EXIT

mkdir -p "$RELEASES_DIR"
chmod 700 "$RELEASES_DIR"

log "Sürüm arşivi doğrulanıyor."
[ -s "$ARCHIVE" ] || fail "Sürüm arşivi bulunamadı veya boş."
[ -s "$INCOMING_ENV" ] || fail "Gelen ortam dosyası bulunamadı veya boş."
chmod 600 "$INCOMING_ENV"
tar -tzf "$ARCHIVE" >/dev/null || fail "Sürüm arşivi okunamadı."

if tar -tzf "$ARCHIVE" | grep -Eq '(^/|(^|/)\.\.(/|$))'; then
  fail "Sürüm arşivi güvenli olmayan yol içeriyor."
fi
if tar -tvzf "$ARCHIVE" | awk 'substr($1,1,1) == "l" || substr($1,1,1) == "h" { found=1 } END { exit found ? 0 : 1 }'; then
  fail "Sürüm arşivi sembolik veya sabit bağlantı içeriyor."
fi
if tar -tzf "$ARCHIVE" | grep -E '(^|/)(\.env|\.env\.[^/]*)$' | grep -Ev '(^|/)\.env\.example$' >/dev/null; then
  fail "Sürüm arşivi ortam dosyası içeriyor."
fi

rm -rf "$NEW_RELEASE"
mkdir -p "$NEW_RELEASE"
chmod 700 "$NEW_RELEASE"
tar -xzf "$ARCHIVE" -C "$NEW_RELEASE"

for required in docker-compose.yml backend/Dockerfile infrastructure/nginx/nginx.conf infrastructure/deploy/common.sh infrastructure/deploy/rollback.sh; do
  [ -f "$NEW_RELEASE/$required" ] || fail "Sürümde gerekli dosya eksik: ${required}"
done

incoming_project="$(sed -n 's/^name:[[:space:]]*//p' "$NEW_RELEASE/docker-compose.yml" | head -n 1)"
[ "$incoming_project" = "ask" ] || fail "Compose proje adı ask olmalıdır."

# Preserve a deployment created by the earlier flat directory layout as a rollback candidate.
if [ ! -L "$DEPLOY_PATH/current" ] && [ -f "$DEPLOY_PATH/docker-compose.yml" ]; then
  legacy="$RELEASES_DIR/legacy-$(date +%Y%m%d%H%M%S)"
  mkdir -p "$legacy"
  for item in docker-compose.yml backend frontend infrastructure .github README.md; do
    if [ -e "$DEPLOY_PATH/$item" ]; then
      cp -a "$DEPLOY_PATH/$item" "$legacy/"
    fi
  done
  if [ -f "$ACTIVE_ENV" ]; then
    cp -p "$ACTIVE_ENV" "$legacy/.env"
    chmod 600 "$legacy/.env"
  fi
  printf '%s\n' "latest" > "$legacy/.image-tag"
  ln -sfn "$legacy" "$DEPLOY_PATH/current"
  log "Önceki düz dizin dağıtımı geri dönüş adayı olarak saklandı: ${legacy}"
fi

PREVIOUS_RELEASE=""
if [ -L "$DEPLOY_PATH/current" ]; then
  PREVIOUS_RELEASE="$(readlink -f "$DEPLOY_PATH/current")"
  [ -d "$PREVIOUS_RELEASE" ] || PREVIOUS_RELEASE=""
fi

log "Veritabanı kimlik bilgileri karşılaştırılıyor."
volume_exists=false
if docker --context rootless volume inspect ask_ask-postgres >/dev/null 2>&1; then
  volume_exists=true
fi

previous_env=""
if [ -f "$ACTIVE_ENV" ]; then
  previous_env="$ACTIVE_ENV"
elif [ -n "$PREVIOUS_RELEASE" ] && [ -f "$PREVIOUS_RELEASE/.env" ]; then
  previous_env="$PREVIOUS_RELEASE/.env"
fi

if [ "$volume_exists" = true ]; then
  if [ -z "$previous_env" ]; then
    fail "ask_ask-postgres volume'u mevcut ancak önceki .env dosyası bulunamadı. Veritabanı parolası karşılaştırılamıyor. Mevcut parolayı doğrulayıp .env dosyasını geri yükleyin. Volume silinmedi."
  fi
  for key in DB_PASSWORD DB_NAME DB_USERNAME; do
    old_value="$(read_env_value "$previous_env" "$key")"
    new_value="$(read_env_value "$INCOMING_ENV" "$key")"
    if [ "$old_value" != "$new_value" ]; then
      fail "${key} mevcut veritabanı yapılandırmasından farklı. Dağıtım durduruldu; eski değer sessizce kullanılmadı ve veritabanı değiştirilmedi. Parola değişikliği için docs/production-deployment.md içindeki güvenli parola değiştirme adımlarını izleyin."
    fi
  done
fi

if [ "$(read_env_value "$INCOMING_ENV" DEV_LOGIN_ENABLED)" != "false" ]; then
  fail "Üretimde DEV_LOGIN_ENABLED=false olmalıdır."
fi
if [ "$(read_env_value "$INCOMING_ENV" COOKIE_SECURE)" != "true" ]; then
  fail "Üretimde COOKIE_SECURE=true olmalıdır."
fi
if [ "$(read_env_value "$INCOMING_ENV" APP_BIND_ADDRESS)" != "127.0.0.1" ]; then
  fail "APP_BIND_ADDRESS 127.0.0.1 olmalıdır."
fi

{
  cat "$INCOMING_ENV"
  printf 'APP_IMAGE_TAG="%s"\n' "$IMAGE_TAG"
} > "$NEW_RELEASE/.env.tmp"
chmod 600 "$NEW_RELEASE/.env.tmp"
mv -f "$NEW_RELEASE/.env.tmp" "$NEW_RELEASE/.env"
printf '%s\n' "$IMAGE_TAG" > "$NEW_RELEASE/.image-tag"
printf '%s\n' "$RELEASE_SHA" > "$NEW_RELEASE/.commit"

log "Compose yapılandırması doğrulanıyor."
compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" config --quiet \
  || fail "Compose yapılandırması geçersiz."

published="$(compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" config --format json \
  | python3 -c 'import json,sys
data=json.load(sys.stdin)
for name, svc in data.get("services", {}).items():
    for port in svc.get("ports") or []:
        print(name, port.get("host_ip", ""), port.get("published", ""), port.get("target", ""))
')"
if [ "$published" != "nginx 127.0.0.1 18081 80" ]; then
  fail "Yalnızca nginx servisi 127.0.0.1:18081 adresinde yayınlanmalıdır. Bulunan yayınlar: ${published:-yok}"
fi

log "Yeni imaj derleniyor: ask-backend:${IMAGE_TAG}. Çalışan sürüm bu aşamada değiştirilmez."
if ! compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" build --pull backend; then
  fail "Yeni imaj derlenemedi. Çalışan sürüm değiştirilmedi."
fi
docker --context rootless image inspect "ask-backend:${IMAGE_TAG}" >/dev/null \
  || fail "Derlenen imaj bulunamadı: ask-backend:${IMAGE_TAG}"
docker --context rootless pull nginx:1.27-alpine >/dev/null
docker --context rootless pull postgres:17-alpine >/dev/null

bind="$(read_env_value "$NEW_RELEASE/.env" APP_BIND_ADDRESS)"
port="$(read_env_value "$NEW_RELEASE/.env" APP_PORT)"
base_url="http://${bind}:${port}"

rollback_to_previous() {
  if [ -z "$PREVIOUS_RELEASE" ]; then
    echo "Önceki çalışan sürüm yok. Bu ilk dağıtım olduğu için geri dönüş yapılmadı." >&2
    echo "Başarısız sürümün uygulama konteynerleri durduruluyor. PostgreSQL verisi ve volume'lar korunuyor." >&2
    compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" stop backend nginx >&2 || true
    return 1
  fi

  local old_migrations new_migrations
  old_migrations="$(migrations_signature "$PREVIOUS_RELEASE")"
  new_migrations="$(migrations_signature "$NEW_RELEASE")"
  if [ "$old_migrations" != "$new_migrations" ]; then
    echo "Otomatik geri dönüş yapılmadı: yeni sürümün Flyway migration dosyaları önceki sürümden farklı." >&2
    echo "Veritabanı yeni şemaya taşınmış olabilir ve önceki uygulama sürümü bu şemayla uyumlu olmayabilir." >&2
    echo "Veritabanı otomatik olarak geri alınmadı. Manuel inceleme için docs/production-deployment.md dosyasına bakın." >&2
    return 1
  fi

  log "Önceki çalışan sürüme dönülüyor: ${PREVIOUS_RELEASE}"
  local previous_env_file="$PREVIOUS_RELEASE/.env"
  [ -f "$previous_env_file" ] || previous_env_file="$ACTIVE_ENV"
  if compose --env-file "$previous_env_file" -f "$PREVIOUS_RELEASE/docker-compose.yml" up -d --remove-orphans --no-build \
    && compose --env-file "$previous_env_file" -f "$PREVIOUS_RELEASE/docker-compose.yml" up -d --no-deps --force-recreate --no-build nginx \
    && check_application_health "$base_url" 24; then
    ln -sfn "$PREVIOUS_RELEASE" "$DEPLOY_PATH/current"
    echo "Önceki sürüm yeniden çalışıyor. Veritabanı volume'una dokunulmadı." >&2
    return 0
  fi
  echo "Önceki sürüme geri dönüş başarısız oldu. Veritabanı volume'una dokunulmadı." >&2
  return 1
}

log "Yeni sürüm başlatılıyor."
deployment_ok=true
if ! compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" up -d --remove-orphans --no-build; then
  deployment_ok=false
fi

if [ "$deployment_ok" = true ]; then
  # Recreate the container proxy so it reloads configuration and upstream connections.
  if ! compose --env-file "$NEW_RELEASE/.env" -f "$NEW_RELEASE/docker-compose.yml" up -d --no-deps --force-recreate --no-build nginx; then
    deployment_ok=false
  fi
fi

if [ "$deployment_ok" = true ] && ! check_application_health "$base_url" 30; then
  deployment_ok=false
fi

if [ "$deployment_ok" != true ]; then
  print_diagnostics "$NEW_RELEASE" "$NEW_RELEASE/.env"
  rollback_to_previous || true
  fail "Dağıtım başarısız oldu. Sürüm: ${RELEASE_ID}"
fi

# Activate the environment file atomically only after the new release is healthy.
env_tmp="$(mktemp "$DEPLOY_PATH/.env.tmp.XXXXXX")"
cp "$NEW_RELEASE/.env" "$env_tmp"
chmod 600 "$env_tmp"
mv -f "$env_tmp" "$ACTIVE_ENV"
chmod 600 "$ACTIVE_ENV"

if [ -n "$PREVIOUS_RELEASE" ] && [ "$PREVIOUS_RELEASE" != "$NEW_RELEASE" ]; then
  ln -sfn "$PREVIOUS_RELEASE" "$DEPLOY_PATH/previous"
fi
ln -sfn "$NEW_RELEASE" "$DEPLOY_PATH/current"

log "Dağıtım tamamlandı. Sürüm: ${RELEASE_ID}, commit: ${RELEASE_SHA}"
compose --env-file "$ACTIVE_ENV" -f "$NEW_RELEASE/docker-compose.yml" ps
