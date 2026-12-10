#!/bin/bash
cd /home/claude/hb
export JAVA_TOOL_OPTIONS= _JAVA_OPTIONS=
mkdir -p build/srvtest build/mptest
javac --release 8 -nowarn -cp /home/claude/ext4/mlmp_server:/home/claude/ext4/server -d build/srvtest test/server/mod_ZZHBSrvTest.java 2>&1 | grep -v Picked
javac --release 8 -nowarn -cp build/classes:build/compilecp:../ext/modloader:../ext4/mlmp_client:../ext/client -d build/mptest test/mod_ZZHBMpTest.java 2>&1 | grep -v Picked
(cd build/srvtest && jar cf ../ZZ_HBSrvTest.jar mod_ZZHBSrvTest.class) 2>&1 | grep -v Picked
(cd build/mptest && jar cf ../ZZ_HBMpTest.jar mod_ZZHBMpTest.class) 2>&1 | grep -v Picked
true
