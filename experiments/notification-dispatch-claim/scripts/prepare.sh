#!/usr/bin/env bash
# 두 커밋의 service, worker jar를 만든다. 사용법: prepare.sh <before 커밋> <after 커밋>
set -euo pipefail
state="$HOME/.local/state/experiments/notification-dispatch-claim"
build() {
  local name="$1" sha
  sha="$(git rev-parse "$2^{commit}")"
  local src="$state/src/$sha"
  mkdir -p "$src" "$state/jars/$name"
  git -C "$(git rev-parse --show-toplevel)" archive "$sha" | tar -x -C "$src"
  (cd "$src" && ./gradlew -q :notification-service:bootJar :notification-worker:bootJar)
  cp "$(ls "$src"/notification-service/build/libs/*.jar | grep -v plain)" "$state/jars/$name/service.jar"
  cp "$(ls "$src"/notification-worker/build/libs/*.jar | grep -v plain)" "$state/jars/$name/worker.jar"
  echo "$sha" > "$state/jars/$name/commit"
}
build before "$1"
build after "$2"
