#!/bin/bash
set -euo pipefail

REGION=eu-north-1
TAG="${1:-latest}"

instance="$(aws cloudformation describe-stacks --region "$REGION" --stack-name CheckersStack \
  --query "Stacks[0].Outputs[?OutputKey=='ServerInstanceId'].OutputValue" --output text)"
command="$(aws ssm send-command --region "$REGION" --instance-ids "$instance" \
  --document-name AWS-RunShellScript --comment "deploy $TAG" \
  --parameters "{\"commands\":[\"/opt/checkers/deploy.sh $TAG\"]}" \
  --query Command.CommandId --output text)"
echo "Deploying $TAG to $instance (command $command)"

status=failed
aws ssm wait command-executed --region "$REGION" --command-id "$command" --instance-id "$instance" && status=ok
aws ssm get-command-invocation --region "$REGION" --command-id "$command" --instance-id "$instance" \
  --query '[StandardOutputContent, StandardErrorContent]' --output text
[ "$status" = ok ]
