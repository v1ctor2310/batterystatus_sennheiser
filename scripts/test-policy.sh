#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -encoding UTF-8 -d "$classes" \
    app/src/main/java/dev/senbattery/BatteryPolicy.java \
    tests/java/dev/senbattery/BatteryPolicyTest.java
java -cp "$classes" dev.senbattery.BatteryPolicyTest
