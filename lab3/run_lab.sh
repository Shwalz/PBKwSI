#!/usr/bin/env bash
set -u
cd "$(dirname "$0")"
mkdir -p logs work
[ -d .venv ] || python3 -m venv .venv
.venv/bin/pip install -q -r requirements.txt 2>/dev/null
if [ "${1:-}" = live ]; then
  [ -f .env ] || { echo "Brak pliku .env (wzór: .env.example)"; exit 1; }
  ACCESS_TTL="${ACCESS_TTL:-30}" exec .venv/bin/python app/client.py
fi
.venv/bin/python -W ignore app/test_client.py 2>&1 | tee logs/lab3.log
