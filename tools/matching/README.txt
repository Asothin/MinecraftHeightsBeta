Making server/names.txt (client name -> server name for the classes the server mod shares with the client)

1. Compile Match.java (needs asm and asm-tree 9.x on the class path).
2. map.txt is the class map (client server), found with:
     java Match classes <client classes dir> <server classes dir> map.txt <client class>...
3. Member pairs come from methods whose bytecode matches exactly:
     java Match xref <client dir> <server dir> map.txt <every pair from map.txt as client=server> > xref.txt
4. python3 ../gen_names.py <built client classes> xref.txt map.txt ../../server/names.txt HBChunk HBStorage HBUpper HBRegionFile HBMirror HBAsm
   lists anything it could not match. (Fields HeightsBeta adds, hbU and hbErr, keep their names.)
build.sh then renames the shared classes with names.txt and checks every reference against the server jar.
