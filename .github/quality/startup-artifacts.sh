#!/usr/bin/env bash
# Для замера берём готовые пакеты двух прямых предков, собранные в этом же dev.
# Версии и подписи должны позволять установку обеих сборок поверх текущей.
set -euo pipefail
artifact=$1
[[ "$GITHUB_REF" == refs/heads/dev && "$GITHUB_EVENT_NAME" == push ]]
[[ "$artifact" == apk || "$artifact" == pin-portable ]]
mkdir -p build/startup-input
for rev in 2 1; do
  sha=$(git rev-parse "HEAD~$rev")
  run=$(gh run list -w build.yml --event push --branch dev --status success --limit 30 \
    --json databaseId,headSha --jq "[.[] | select(.headSha == \"$sha\")] | .[0].databaseId // empty")
  run=${run%$'\r'}
  [[ "$run" =~ ^[0-9]+$ ]] || { echo "::error::Нет успешной сборки dev для $sha"; exit 1; }
  gh run download "$run" --name "$artifact" --dir "build/startup-input/$rev"
done
git rev-parse HEAD~2 HEAD~1 HEAD > build/startup-input/revisions.txt
