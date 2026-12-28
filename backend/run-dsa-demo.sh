#!/usr/bin/env bash
# Compiles ONLY the pure-Java DSA package (no Maven, no Spring) and runs the console demo / self-test.
set -e
cd "$(dirname "$0")"
rm -rf /tmp/smartdesk-dsa && mkdir -p /tmp/smartdesk-dsa
javac -d /tmp/smartdesk-dsa src/main/java/com/smartdesk/dsa/*.java
java -cp /tmp/smartdesk-dsa com.smartdesk.dsa.DsaDemo
