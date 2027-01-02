#!/usr/bin/env bash
# При повторном запуске не сравниваем сборку с самой собой или с более новой.
set -eu
gh run list -w build.yml --event push --branch dev --status success --limit 30 \
  --json databaseId,number,headSha \
  --jq "[.[] | select(.number < $GITHUB_RUN_NUMBER and .headSha != \"$GITHUB_SHA\")] | .[0].databaseId // empty"
