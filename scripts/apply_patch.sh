#!/usr/bin/env bash
# Overlays the multi-account + liquid glass patch onto the MEGA upstream checkout.
# Usage: apply_patch.sh <target-checkout-dir>
set -euo pipefail

TARGET="${1:?usage: apply_patch.sh <target-checkout-dir>}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

if [ ! -d "$TARGET/app" ]; then
  echo "ERROR: $TARGET does not look like the meganz/android checkout (no ./app)" >&2
  exit 1
fi

echo "Applying patch overlay: $ROOT/patch -> $TARGET"
cp -a "$ROOT/patch/." "$TARGET/"

echo "Files applied:"
(cd "$ROOT/patch" && find . -type f | sort | sed 's/^/  - /')
