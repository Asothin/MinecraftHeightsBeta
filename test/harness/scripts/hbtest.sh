#!/bin/bash
# hbtest.sh <name> <mode> <homeName> <with-heightsbeta yes|no> <extra mods: none|full> <classpath dirs...>
cd /home/claude/probe
name=$1; mode=$2; home=$3; withhb=$4; extra=$5; shift 5
export JAVA_TOOL_OPTIONS= _JAVA_OPTIONS=
ASM=/opt/gradle-8.14.3/lib/asm-9.7.1.jar:/opt/gradle-8.14.3/lib/asm-tree-9.7.1.jar
# ModLoaderMP on the classpath: MP=real (default; the user's ModLoaderMP), MP=none (not installed)
case "${MP:-real}" in none) MPDIR=;; *) MPDIR=../ext4/mlmp_client;; esac
H=$PWD/hbhome_$home; M=$H/.minecraft/mods
if [ "$mode" = "full" ]; then rm -rf $H; fi
rm -rf $M; mkdir -p $M
[ "$withhb" = "yes" ] && cp /home/claude/hb/build/HeightsBeta.jar $M/HeightsBeta.jar
if [ "$extra" = "full" ]; then
  cp /mnt/user-data/uploads/093da913-b1.7.3_BetaTweaks_v1.2.2_CLIENT.zip $M/b1.7.3_BetaTweaks_v1.2.2_CLIENT.zip
  cp /mnt/user-data/uploads/2a6b8d55-DistantBeta.jar $M/DistantBeta.jar
fi
cp /home/claude/hb/build/test/ZZ_HBTest.jar $M/
OUT=$PWD/hbres_$name.txt; rm -f $OUT
timeout 600 java -Dheightsbeta.debug=true -Dhbtest.mode=$mode -Dhbtest.out=$OUT -Dhbtest.column=$H/column.txt -Dprobe.timeout=550000 -Djava.awt.headless=true \
  --add-opens java.base/java.net=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.lang.reflect=ALL-UNNAMED \
  -Duser.home=$H -cp build/launcher:$ASM HarnessLauncher build/game $MPDIR "$@" ../ext/modloader ../ext/client build/stubs > hblog_$name.log 2>&1
echo "== $name ($mode) exit $?"
grep -E '^(FAIL|RESULT)' $OUT 2>/dev/null | sed 's/^/   /'
[ -f $OUT ] || { echo "   no results"; grep -v 'class,load\|Picked' hblog_$name.log | grep -iE 'exception|error|HeightsBeta' | head -20; }
