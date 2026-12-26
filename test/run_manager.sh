#!/bin/bash
# Tests Tv.java, Apps.java and TvFinder.java with stand-ins for Android. Needs libandroid-json-org-java.
cd "$(dirname "$0")/.."; unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS; out=$(mktemp -d); J=/usr/share/java/json-android.jar
javac -nowarn -Xlint:-options -cp $J -d $out $(find test/fakes -name '*.java') src/app/tapremote/core/*.java src/app/tapremote/{Tv,Apps,TvFinder}.java test/app/tapremote/TvTest.java || exit 1
python3 test/mock_tv.py 1.3 6466 > $out/mock.log 2>&1 & pid=$!; sleep 2; timeout 170 java -cp $out:$J app.tapremote.TvTest; rc=$?; kill $pid; tail -n +2 $out/mock.log | tail; exit $rc
