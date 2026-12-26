#!/bin/bash
set -euo pipefail

props="${1:?usage: put-parameters.sh <kafka-client.properties> [github-user]}"
REGION=eu-north-1

get() { grep -E "^$1=" "$props" | head -1 | cut -d= -f2-; }

put() {
  printf '%s' "$3" | aws ssm put-parameter --region "$REGION" --overwrite \
    --name "/checkers/$1" --type "$2" --value file:///dev/stdin >/dev/null
  echo "stored /checkers/$1 ($2)"
}

jaas="$(get sasl.jaas.config)"
put kafka/bootstrap-servers String "$(get bootstrap.servers)"
put kafka/username String "$(printf '%s' "$jaas" | sed -E 's/.*username="([^"]*)".*/\1/')"
put kafka/password SecureString "$(printf '%s' "$jaas" | sed -E 's/.*password="([^"]*)".*/\1/')"

if [ -n "${2:-}" ]; then
  read -rsp "GHCR token (read:packages) for $2: " token
  echo
  put ghcr/user String "$2"
  put ghcr/token SecureString "$token"
fi
