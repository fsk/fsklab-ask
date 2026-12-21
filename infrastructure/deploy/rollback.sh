#!/usr/bin/env bash
# Manual rollback to the previous application release.
# Runs on the production server as the deploy user.
# Usage: DEPLOY_PATH=/opt/fsklab/ask bash infrastructure/deploy/rollback.sh
set -euo pipefail
set +x

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

DEPLOY_PATH="${DEPLOY_PATH:-/opt/fsklab/ask}"
[ "$DEPLOY_PATH" = "/opt/fsklab/ask" ] || fail "DEPLOY_PATH /opt/fsklab/ask olmalıdır."

configure_rootless_docker

[ -L "$DEPLOY_PATH/previous" ] || fail "Geri dönülecek önceki sürüm bulunamadı: ${DEPLOY_PATH}/previous"
previous="$(readlink -f "$DEPLOY_PATH/previous")"
current=""
if [ -L "$DEPLOY_PATH/current" ]; then
  current="$(readlink -f "$DEPLOY_PATH/current")"
fi
[ -d "$previous" ] && [ -f "$previous/docker-compose.yml" ] || fail "Önceki sürüm dizini geçersiz: ${previous}"

env_file="$previous/.env"
[ -f "$env_file" ] || env_file="$DEPLOY_PATH/.env"
[ -f "$env_file" ] || fail "Önceki sürümün ortam dosyası bulunamadı."

if [ -n "$current" ] && [ "$(migrations_signature "$current")" != "$(migrations_signature "$previous")" ]; then
  echo "UYARI: Mevcut sürüm ile önceki sürümün Flyway migration dosyaları farklı." >&2
  echo "Veritabanı şeması yeni sürüme göre değişmiş olabilir. Önceki uygulama bu şemayla başlamayabilir." >&2
  echo "Veritabanı otomatik olarak geri alınmaz. Devam etmek için CONFIRM_MIGRATION_ROLLBACK=yes tanımlayın." >&2
  if [ "${CONFIRM_MIGRATION_ROLLBACK:-}" != "yes" ]; then
    fail "Migration farkı nedeniyle geri dönüş onay bekliyor."
  fi
fi

image_tag="$(cat "$previous/.image-tag" 2>/dev/null || true)"
if [ -n "$image_tag" ] && [ "$image_tag" != "latest" ]; then
  docker --context rootless image inspect "ask-backend:${image_tag}" >/dev/null \
    || fail "Önceki sürümün imajı bulunamadı: ask-backend:${image_tag}"
fi

log "Önceki sürüm başlatılıyor: ${previous}"
compose --env-file "$env_file" -f "$previous/docker-compose.yml" up -d --remove-orphans --no-build
compose --env-file "$env_file" -f "$previous/docker-compose.yml" up -d --no-deps --force-recreate --no-build nginx

bind="$(read_env_value "$env_file" APP_BIND_ADDRESS)"
port="$(read_env_value "$env_file" APP_PORT)"
if ! check_application_health "http://${bind:-127.0.0.1}:${port:-18081}" 24; then
  print_diagnostics "$previous" "$env_file"
  fail "Geri dönülen sürüm sağlık kontrolünden geçemedi. Veritabanı volume'una dokunulmadı."
fi

env_tmp="$(mktemp "$DEPLOY_PATH/.env.tmp.XXXXXX")"
cp "$env_file" "$env_tmp"
chmod 600 "$env_tmp"
mv -f "$env_tmp" "$DEPLOY_PATH/.env"

if [ -n "$current" ]; then
  ln -sfn "$current" "$DEPLOY_PATH/previous"
fi
ln -sfn "$previous" "$DEPLOY_PATH/current"
log "Geri dönüş tamamlandı: ${previous}. PostgreSQL verisi değiştirilmedi."
