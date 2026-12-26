#!/bin/bash
# Runs the connection tests against the simulated TV, once with TLS 1.3 and once with TLS 1.2.
cd "$(dirname "$0")/.."; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; out=$(mktemp -d)
javac -nowarn --release 8 -d $out src/app/tapremote/core/*.java test/CoreTest.java 2>&1 | grep -v warning
rc=0; b=16466
for v in 1.3 1.2; do b=$((b+100)); python3 test/mock_tv.py $v $b > $out/mock.log 2>&1 & pid=$!; sleep 2
  echo "== TLS $v"; java -cp $out CoreTest $b $out/id$v || rc=1; kill $pid; wait $pid 2>/dev/null; tail -n +2 $out/mock.log | tail -8; done
exit $rc
