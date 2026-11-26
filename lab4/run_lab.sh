#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
mkdir -p build logs results
javac -d build src/*.java
for mode in demo zad1 zad2 zad3; do
  java -cp build Main "$mode" | tee "logs/$mode.log"
done
[ -d .venv ] || python3 -m venv .venv
.venv/bin/pip install -q matplotlib 2>/dev/null
.venv/bin/python wykres.py
