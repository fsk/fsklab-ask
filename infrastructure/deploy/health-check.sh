#!/usr/bin/env bash
# Checks backend health, API and frontend through the local application entry point.
# Usage: bash infrastructure/deploy/health-check.sh [http://127.0.0.1:18081]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=common.sh
source "$SCRIPT_DIR/common.sh"

base_url="${1:-http://127.0.0.1:18081}"
check_application_health "$base_url" "${HEALTH_ATTEMPTS:-3}"
