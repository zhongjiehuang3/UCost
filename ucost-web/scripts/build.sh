#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
"${UCOST_NODE:-node}" test_engine.js
"${UCOST_NODE:-node}" --test test_*.cjs
"${UCOST_MAVEN:-mvn}" --batch-mode verify
echo 'Built target/ucost.war'
