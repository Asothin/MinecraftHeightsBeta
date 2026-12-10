#!/bin/bash
# mptest.sh <name> <server mode> <server HB yes|no> <allow true|false> <fresh yes|no> <client mode> <client HB yes|no> [client classpath dirs...]
name=$1; smode=$2; shb=$3; allow=$4; fresh=$5; cmode=$6; chb=$7; shift 7
export JAVA_TOOL_OPTIONS= _JAVA_OPTIONS=
A=/opt/gradle-8.14.3/lib; ASM=$A/asm-9.7.1.jar:$A/asm-tree-9.7.1.jar
OPENS=$(cat /home/claude/srvprobe/opens.txt)
B=/home/claude/hb/build
S=/home/claude/mpt/srv_$name; C=/home/claude/mpt/cli_$name
PORT=${PORT:-25599}
[ "$fresh" = "yes" ] && rm -rf $S
mkdir -p $S/mods $S/config; rm -f $S/mods/*.jar $S/stopflag $S/srvres_$smode.txt
cp /home/claude/srvprobe/run/server.jar $S/
sed "s/^server-port=.*/server-port=$PORT/" /home/claude/srvprobe/run/server.properties > $S/server.properties
cp $B/ZZ_HBSrvTest.jar $S/mods/
[ "$shb" = "yes" ] && cp $B/server_HeightsBeta.jar $S/mods/
printf 'enabled=true\ndebug=true\nallowPlayersWithoutHeightsBeta=%s\n' $allow > $S/config/HeightsBeta.properties
cd $S
( while [ ! -f $S/stopflag ]; do sleep 1; done; echo stop ) | timeout 400 java $OPENS -Dhbsrv.mode=$smode -Dhbsrv.out=$S/srvres_$smode.txt -Dhbsrv.coords=$S/coords.txt -Dhbsrv.world=$S/world \
   -cp /home/claude/srvprobe/support:$A/asm-9.7.1.jar ServerLauncher server.jar /home/claude/srvprobe/support > $S/server_log_$smode.txt 2>&1 &
SPID=$!
for i in $(seq 1 120); do grep -q 'Done (' $S/server_log_$smode.txt 2>/dev/null && break; sleep 1; done
if [ "$cmode" != "none" ]; then
  rm -rf $C; mkdir -p $C/.minecraft/mods
  [ "$chb" = "yes" ] && cp $B/HeightsBeta.jar $C/.minecraft/mods/
  cp $B/ZZ_HBMpTest.jar $C/.minecraft/mods/
  if [ "${EXTRA:-none}" = "full" ]; then
    cp /mnt/user-data/uploads/093da913-b1.7.3_BetaTweaks_v1.2.2_CLIENT.zip $C/.minecraft/mods/b1.7.3_BetaTweaks_v1.2.2_CLIENT.zip
    cp /mnt/user-data/uploads/2a6b8d55-DistantBeta.jar $C/.minecraft/mods/DistantBeta.jar
  fi
  cd /home/claude/probe
  timeout 300 java -Dprobe.timeout=280000 -Dheightsbeta.debug=true -Dhbtest.mode=$cmode -Dhbtest.out=$C/res.txt -Dhbtest.coords=$S/coords.txt -Dhbtest.port=$PORT -Djava.awt.headless=true \
    --add-opens java.base/java.net=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.lang.reflect=ALL-UNNAMED \
    -Duser.home=$C -cp build/launcher:$ASM HarnessLauncher build/game ../ext4/mlmp_client "$@" ../ext/modloader ../ext/client build/stubs > $C/client_log.txt 2>&1
  echo "== $name client ($cmode) exit $?"
  grep -E '^(FAIL|RESULT)' $C/res.txt 2>/dev/null | sed 's/^/   /'
  [ -f $C/res.txt ] || { echo "   no client results"; grep -iE 'exception|error|HeightsBeta' $C/client_log.txt | head -20; }
else
  sleep ${HOLD:-5}
fi
touch $S/stopflag
wait $SPID
echo "== $name server ($smode) $(grep -c '^PASS' $S/srvres_$smode.txt 2>/dev/null) passed"
grep -E '^FAIL' $S/srvres_$smode.txt 2>/dev/null | sed 's/^/   /'
grep -iE 'HeightsBeta\]|exception' $S/server_log_$smode.txt | grep -v '^\s*at ' | head -30 | sed 's/^/   srv: /'
