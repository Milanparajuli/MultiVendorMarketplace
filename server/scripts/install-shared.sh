#!/usr/bin/env bash
# Installs the shared libraries into the local Maven repository, in dependency order. Services build against
# the installed versions. Extra arguments go to Maven, e.g. scripts/install-shared.sh -DskipTests
set -euo pipefail
cd "$(dirname "$0")/.."
for lib in shared-kernel shared-persistence shared-test; do
  (cd "$lib" && ./mvnw -q -B install "$@")
done
