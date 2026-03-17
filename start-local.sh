#!/usr/bin/env bash
# Start eureka-session-svc for local development.
#
# DynamoDB Local is managed by NoSQL Workbench (port 8000).
# Open NoSQL Workbench first — it starts DynamoDB Local automatically.
#
# Session service: http://localhost:8080
set -euo pipefail

PIDS=()

cleanup() {
  echo ""
  echo "==> Stopping session service..."
  for pid in "${PIDS[@]}"; do
    kill "$pid" 2>/dev/null || true
  done
  wait 2>/dev/null || true
}
trap cleanup EXIT INT TERM

# ── 1. Wait for NoSQL Workbench's DynamoDB Local on port 8000 ────────────────
echo -n "==> Waiting for DynamoDB Local on port 8000 (open NoSQL Workbench if not running)"
for i in $(seq 1 60); do
  if curl -sf http://localhost:8000 >/dev/null 2>&1; then break; fi
  sleep 1
  echo -n "."
done
echo " ready."

# ── 2. Spring Boot (local profile, table auto-created on startup) ─────────────
echo "==> Starting eureka-session-svc on port 8080 (profile: local)..."
./gradlew bootRun --args='--spring.profiles.active=local' &
PIDS+=($!)

echo ""
echo "Services running — press Ctrl+C to stop."
echo "  DynamoDB Local : http://localhost:8000  (managed by NoSQL Workbench)"
echo "  Session service: http://localhost:8080/health"
echo ""

wait
