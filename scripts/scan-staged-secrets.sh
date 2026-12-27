#!/bin/sh
if command -v gitleaks >/dev/null 2>&1; then
  exec gitleaks git --pre-commit --staged --redact --no-banner
fi
echo "gitleaks is not installed, skipping the secret scan (CI still runs it)"
