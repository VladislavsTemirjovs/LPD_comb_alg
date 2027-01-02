#!/usr/bin/env bash
# Starts the published Tower Defense optimizer image with the Timefold Enterprise license mounted read-only.
#
# Usage:   scripts/run-docker.sh [path/to/timefold-license.pem]
# Env:     PORT (first host port to try, default 8081), TAG (default 1.4.0), TD_NAME (container, default td-optimizer)
# Works in Linux, macOS, WSL and Git Bash (Windows) with Docker running.
#
# The license is looked up in this order: the argument, $TIMEFOLD_LICENSE_PATH, ~/timefold-license.pem and, in WSL,
# /mnt/c/Users/*/timefold-license.pem. Its content is never read or printed; the file is only mounted. Without a
# license the server still starts (solving and battles work) but the score explanation is unavailable.
# If the host port is taken, the next free one is used. Stop and remove with:  docker rm -f td-optimizer
# (no --rm: with --rm Docker Desktop does not return when the port is taken, it waits for the auto-removal)
set -euo pipefail

IMAGE="vladislavstemirjovs/tower-defense-optimizer:${TAG:-1.4.0}"
NAME="${TD_NAME:-td-optimizer}"
PORT="${PORT:-8081}"
SECRET=/run/secrets/timefold-license.pem

die() { echo "ERROR: $*" >&2; exit 1; }

command -v docker >/dev/null 2>&1 || die "docker not found; install Docker Desktop / Docker Engine"
docker info >/dev/null 2>&1 || die "the Docker daemon is not running; start Docker Desktop and retry"

# --- 1. license ------------------------------------------------------------------------------------------------------
LIC=""
for candidate in "${1:-}" "${TIMEFOLD_LICENSE_PATH:-}" "$HOME/timefold-license.pem" /mnt/c/Users/*/timefold-license.pem; do
  if [ -n "$candidate" ] && [ -f "$candidate" ] && [ -r "$candidate" ]; then
    LIC="$candidate"
    break
  fi
done
if [ -n "${1:-}" ] && [ "$LIC" != "$1" ]; then
  die "license file '$1' not found or not readable"
fi

MOUNT=()
if [ -n "$LIC" ]; then
  HOST_PATH="$LIC"
  if command -v cygpath >/dev/null 2>&1; then   # Git Bash: give Docker a Windows path and keep it unconverted
    HOST_PATH="$(cygpath -w "$LIC")"
    export MSYS_NO_PATHCONV=1
  fi
  MOUNT=(-v "$HOST_PATH:$SECRET:ro")
  echo "License: $LIC (mounted read-only)"
else
  echo "WARNING: no Timefold license found - starting without it (score explanation will be unavailable)."
  echo "         Pass the path as an argument: scripts/run-docker.sh /path/to/timefold-license.pem"
fi

# --- 2. image --------------------------------------------------------------------------------------------------------
echo "Pulling $IMAGE ..."
docker pull "$IMAGE" >/dev/null || die "could not pull $IMAGE"

# --- 3. container on the first free port -----------------------------------------------------------------------------
docker rm -f "$NAME" >/dev/null 2>&1 || true
STARTED=""
for p in $(seq "$PORT" $((PORT + 20))); do
  if out=$(docker run -d --name "$NAME" -p "$p:8080" "${MOUNT[@]}" "$IMAGE" 2>&1); then
    STARTED="$p"
    break
  fi
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  case "$out" in
    *"already allocated"*|*"not available"*|*"address already in use"*|*"Only one usage"*)
      echo "Port $p is taken, trying $((p + 1)) ..." ;;
    *) die "docker run failed: $out" ;;
  esac
done
[ -n "$STARTED" ] || die "no free port in $PORT..$((PORT + 20)); set PORT=<port> and retry"
URL="http://localhost:$STARTED"

# --- 4. wait until the server answers --------------------------------------------------------------------------------
echo -n "Starting"
info=""
for _ in $(seq 1 90); do
  if ! docker ps -q --filter "name=^${NAME}$" | grep -q .; then
    echo; docker logs "$NAME" 2>&1 | tail -20 || true
    die "the container stopped during start-up"
  fi
  if info=$(docker exec "$NAME" wget -qO- http://localhost:8080/api/info 2>/dev/null) && [ -n "$info" ]; then
    break
  fi
  echo -n "."; sleep 2
done
echo
[ -n "$info" ] || die "the server did not answer within 3 minutes; see: docker logs $NAME"

case "$info" in
  *'"scoreAnalysis":true'*) echo "Timefold license: OK (score analysis available)" ;;
  *) echo "WARNING: Timefold license not loaded - score explanation unavailable (the UI shows a warning)." ;;
esac
echo
echo "Ready:  $URL"
echo "Stop:   docker rm -f $NAME"
