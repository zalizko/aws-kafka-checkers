#!/bin/bash
set -euo pipefail

TAG="${1:-latest}"
REGION="${AWS_REGION:-eu-north-1}"

param() {
  aws ssm get-parameter --region "$REGION" --name "/checkers/$1" --with-decryption --query Parameter.Value --output text
}

REGISTRY="$(param images/registry)"
if GHCR_TOKEN="$(param ghcr/token 2>/dev/null)"; then
  echo "$GHCR_TOKEN" | docker login ghcr.io --username "$(param ghcr/user)" --password-stdin
fi

export SPRING_PROFILES_ACTIVE=prod
export KAFKA_BOOTSTRAP_SERVERS="$(param kafka/bootstrap-servers)"
export KAFKA_USERNAME="$(param kafka/username)"
export KAFKA_PASSWORD="$(param kafka/password)"
export CHECKERS_GATEWAY_ALLOWEDORIGINS="$(param web/allowed-origins)"
export JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"

start() {
  local name="$1"
  shift
  docker pull "$REGISTRY/checkers-$name:$TAG"
  docker rm --force "$name" >/dev/null 2>&1 || true
  docker run --detach --name "$name" --restart unless-stopped --memory 768m \
    --log-driver awslogs --log-opt awslogs-region="$REGION" \
    --log-opt awslogs-group=/checkers/app --log-opt awslogs-stream="$name" \
    -e SPRING_PROFILES_ACTIVE -e KAFKA_BOOTSTRAP_SERVERS -e KAFKA_USERNAME -e KAFKA_PASSWORD -e JAVA_TOOL_OPTIONS \
    "$@" "$REGISTRY/checkers-$name:$TAG"
}

start game-service
start gateway --publish 80:8080 -e CHECKERS_GATEWAY_ALLOWEDORIGINS
docker image prune --force
echo "Deployed $TAG"
