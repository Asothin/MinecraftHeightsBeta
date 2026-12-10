#!/bin/bash
set -e
cd "$(dirname "$0")"
export JAVA_TOOL_OPTIONS= _JAVA_OPTIONS=
rm -rf build/test && mkdir -p build/test/classes
javac --release 8 -nowarn -cp build/classes:build/compilecp:../ext/modloader:../ext/client -d build/test/classes test/mod_ZZHBTest.java 2>&1 | grep -v Picked || true
(cd build/test/classes && jar cf ../ZZ_HBTest.jar mod_ZZHBTest.class)
