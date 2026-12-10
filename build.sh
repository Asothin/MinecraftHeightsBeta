#!/bin/bash
# Builds HeightsBeta.jar (client) and server_HeightsBeta.jar (server).
# Needs JDK 9+ (for --release 8) and the ASM 9 jars.
set -e
cd "$(dirname "$0")"
export JAVA_TOOL_OPTIONS= _JAVA_OPTIONS=
CLIENT=${CLIENT:-../ext/client}            # extracted minecraft b1.7.3 client jar
MODLOADER=${MODLOADER:-../ext/modloader}   # extracted ModLoader B1.7.3
MLMP=${MLMP:-../ext4/mlmp_client}          # extracted ModLoaderMP (client part)
SERVER=${SERVER:-../ext4/server}           # extracted minecraft_server b1.7.3
MLMPS=${MLMPS:-../ext4/mlmp_server}        # extracted ModLoaderMP server (with ModLoader server)
ASMDIR=${ASMDIR:-/opt/gradle-8.14.3/lib}
ASM=$ASMDIR/asm-9.7.1.jar:$ASMDIR/asm-tree-9.7.1.jar:$ASMDIR/asm-commons-9.7.1.jar
FILTER='Picked|^Note:|warning: \[removal\]|sun.misc.Unsafe|^\s+\^$|^[0-9]+ warnings?$|^\s+(private|public|static|U|Field|final|throw|return|try)'
rm -rf build/tools build/compilecp build/classes build/jar build/HeightsBeta.jar \
       build/scompilecp build/sshared build/sclasses build/sjar build/server_HeightsBeta.jar
mkdir -p build/tools build/compilecp build/classes build/jar/heightsbeta build/scompilecp build/sshared build/sclasses build/sjar/heightsbeta
javac -nowarn -cp $ASM -d build/tools tools/BuildTool.java 2>&1 | grep -v Picked || true
BT="java -cp build/tools:$ASM BuildTool"

# ------------------------------------------------------------------ client
# members HeightsBeta adds at runtime, for compiling against
$BT augment $CLIENT/lm.class build/compilecp/lm.class f:hbU:LHBUpper\; f:hbErr:Z
$BT augment $CLIENT/mm.class build/compilecp/mm.class f:hbTall:Z f:hbNet:Lnb\; m:hb\$chunkExists:\(II\)Z
# HBMirror uses sun.misc.Unsafe (present in Java 8), which --release 8 hides; it uses only java.* otherwise.
javac -source 8 -target 8 -nowarn -Xlint:-options -d build/classes src/HBMirror.java 2>&1 | grep -E 'error' || true
javac --release 8 -nowarn -Xlint:-options -cp build/classes:build/compilecp:$MODLOADER:$MLMP:$CLIENT:$ASM -d build/classes $(ls src/*.java | grep -v HBMirror) 2>&1 | grep -v -E "$FILTER" || true
test -f build/classes/mod_HeightsBeta.class
test -f build/classes/HBNetClient.class
java -cp build/tools:$ASM BuildTool relocate build/jar build/classes $ASMDIR/asm-9.7.1.jar $ASMDIR/asm-tree-9.7.1.jar $ASMDIR/asm-commons-9.7.1.jar
mv build/jar/HBWorld.class build/jar/heightsbeta/HBWorld.template
cp LICENSE-ASM.txt build/jar/heightsbeta/
$BT linkcheck build/jar:build/classes:build/compilecp:$MLMP:$MODLOADER:$CLIENT build/jar
(cd build/jar && rm -f ../HeightsBeta.jar && jar cf ../HeightsBeta.jar .)
ls -la build/HeightsBeta.jar

# ------------------------------------------------------------------ server
# The storage/chunk logic is the client's, renamed to the server's obfuscated names.
SHARED="HBChunk HBStorage HBUpper HBRegionFile HBMirror HBAsm"
$BT remap server/names.txt build/classes build/sshared $SHARED
$BT augment $SERVER/hi.class build/scompilecp/hi.class f:hbU:LHBUpper\; f:hbErr:Z
$BT augment $SERVER/y.class build/scompilecp/y.class public
javac --release 8 -nowarn -Xlint:-options -cp build/sshared:build/scompilecp:$MLMPS:$SERVER:$ASM -d build/sclasses server/*.java 2>&1 | grep -v -E "$FILTER" || true
test -f build/sclasses/mod_HeightsBeta.class
java -cp build/tools:$ASM BuildTool relocate build/sjar build/sshared build/sclasses $ASMDIR/asm-9.7.1.jar $ASMDIR/asm-tree-9.7.1.jar $ASMDIR/asm-commons-9.7.1.jar
mv build/sjar/HBWorldServer.class build/sjar/heightsbeta/HBWorldServer.template
cp LICENSE-ASM.txt build/sjar/heightsbeta/
$BT linkcheck build/sjar:build/sclasses:build/scompilecp:$MLMPS:$SERVER build/sjar
(cd build/sjar && rm -f ../server_HeightsBeta.jar && jar cf ../server_HeightsBeta.jar .)
ls -la build/server_HeightsBeta.jar
