#!/bin/sh
# Every event=... the hook writes has a meaning in docs/log_meanings.tsv, and
# docs/Logs.md is regenerated (python3 tools/log_dictionary.py).
cd "$(dirname "$0")/.." || exit 1
python3 -I tools/log_dictionary.py --check
