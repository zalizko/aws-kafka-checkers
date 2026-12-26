#!/bin/bash
set -euo pipefail

REGION=eu-north-1
STACK=CheckersStack
dist="$(cd "$(dirname "$0")/../.." && pwd)/frontend/dist"

if [ ! -f "$dist/index.html" ]; then
  echo "No frontend build in $dist: run ./gradlew :frontend:assemble first" >&2
  exit 1
fi

output() {
  aws cloudformation describe-stacks --region "$REGION" --stack-name "$STACK" \
    --query "Stacks[0].Outputs[?OutputKey=='$1'].OutputValue" --output text
}

aws s3 sync "$dist" "s3://$(output SiteBucket)" --region "$REGION" --delete --no-progress
invalidation="$(aws cloudfront create-invalidation --distribution-id "$(output DistributionId)" --paths '/*' \
  --query Invalidation.Id --output text)"
echo "CloudFront invalidation $invalidation started"
echo "Site: $(output Url)"
