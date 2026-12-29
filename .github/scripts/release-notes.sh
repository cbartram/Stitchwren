#!/usr/bin/env bash
# Prints the notes for a release page: the part of CHANGELOG.md for the tag, how to install it, and the checksum.
# Fails when the changelog has nothing to say about the tag.
#
#   release-notes.sh <tag> [<sha256 of the .dmg>] [<address of the repository>]
set -euo pipefail

tag=${1:?The tag is missing, such as v0.5.0}
sha256=${2:-}
repository=${3:-https://github.com/cbartram/Stitchwren}
changelog=$(dirname "${BASH_SOURCE[0]}")/../../CHANGELOG.md

section=$(tr -d '\r' < "$changelog" | awk -v tag="$tag" '
  /^## / { inside = ($2 == tag); next }
  inside { print }
' | sed -e '/./,$!d')

if ! grep -q "^### What's \(new\|changed\|fixed\)$" <<< "$section" || ! grep -q '^- ' <<< "$section"; then
  echo "CHANGELOG.md needs a part \"## $tag (date)\" with What's new, What's changed or What's fixed." >&2
  exit 1
fi
other=$(grep '^### ' <<< "$section" | grep -v -x -e "### What's new" -e "### What's changed" -e "### What's fixed" \
  -e "### Good to know" || true)
if [[ -n "$other" ]]; then
  echo "CHANGELOG.md has a heading that release notes don't use: $other" >&2
  exit 1
fi

name=Stitchwren-${tag#v}.dmg
cat <<EOF
An early version of Stitchwren for Macs with Apple silicon (M1 or later). Please try every design on scrap fabric first.

$(sed -e "s/^### What's new$/## ✨ What's new/" -e "s/^### What's changed$/## 🔧 What's changed/" \
  -e "s/^### What's fixed$/## 🐛 What's fixed/" -e "s/^### Good to know$/## ⚠️ Good to know/" <<< "$section")

## 📦 Install
Download \`$name\` under **Assets** below. [Installing Stitchwren on a Mac]($repository/blob/$tag/docs/install-mac.md) has every step, also for the first start.
EOF
if [[ -n "$sha256" ]]; then
  printf '\nSHA-256 of `%s`: `%s`\n' "$name" "$sha256"
fi
