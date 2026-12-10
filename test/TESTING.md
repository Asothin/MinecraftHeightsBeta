# Headless tests

These tests run the real Beta 1.7.3 client and server, with ModLoader, ModLoaderMP, OptiFine, DistantBeta and BetaTweaks, without a display.
LWJGL is replaced by generated no-op stubs. Test mods play through scripted scenarios and write PASS/FAIL lines.

The scripts were written for the machine HeightsBeta was built on. Paths in `harness/scripts/*.sh` point at extracted jars and need adapting.

## Pieces

- `harness/stubgen/StubGen.java` scans the client, ModLoader and OptiFine class files for every LWJGL class, method and field they use, and generates empty stand-ins.
  - `StubGenDB.java` does the same for DistantBeta's patched classes, if you test them without `DistantBeta.jar`.
  - `StubSupport.java` gives the stubs real NIO buffers.
- `harness/launcher/HarnessLauncher.java` loads the game in a `URLClassLoader`, the way old launchers did (ModLoader needs one).
  - It also patches ModLoader in memory so it runs on Java 9 or newer.
  - It loads mods in Windows (alphabetical) order.
  - The game itself still expects Java 8; the patches only matter to this harness.
- `harness/game/HarnessMC.java` is a `Minecraft` subclass with a session and dummy AWT components.
- `harness/server/ServerLauncher.java` does the same for `server.jar` with ModLoaderMP (server).
- `harness/mpstub/` holds stand-ins for ModLoaderMP, for testing without the real one.

## Singleplayer: `mod_ZZHBTest.java`

Modes, selected by `-Dhbtest.mode=`:

- `full`
  - Builds above y=127: blocks, a platform, torch, chest, sign, pig, door, sapling, piston and an item to pick up.
  - Saves, then inspects the vanilla and HeightsBeta region files.
  - Reloads and re-checks everything.
  - Tests empty-record removal.
  - Builds a portal at y=181 and goes to the Nether and back through it.
- `vanilla` (run without HeightsBeta)
  - Opens the same world and checks it loads cleanly.
  - Changes a block below y=128.
- `recheck` (with HeightsBeta again)
  - Checks that blocks above y=127 survived the vanilla session.

`harness/scripts/run_all12.sh` runs `full`, `vanilla` and `recheck` without ModLoaderMP, and `full` with ModLoaderMP for every install variant (vanilla, OptiFine HD_G, HD_S_G, DistantBeta with each, plus BetaTweaks).

## Multiplayer: `mod_ZZHBMpTest.java` (client) and `server/mod_ZZHBSrvTest.java` (server)

`harness/scripts/mptest.sh` starts a server with the server test mod, runs a client against it, stops the server and prints both results.
`harness/scripts/build_mptests.sh` builds both test mods.

Server modes (`-Dhbsrv.mode=`):

- `build` — builds a column, a platform at y=180, a sign, a torch, a pen with a pig at y=191 and a gold block at y=255. Teleports the player onto the platform and gives it stone. Reacts to the client's changes with its own (single, multi-block and region updates above y=127, one crossing y=128). Kills the player once and sends it to the Nether.
- `verify` — restarted server: everything is still there; the vanilla chunk file is vanilla; the HeightsBeta record holds the blocks, the sign and the pig.
- `allow` — `allowPlayersWithoutHeightsBeta=true`: keeps changing blocks below, above and across y=128.
- `vanilla` — server without HeightsBeta.

Client modes (`-Dhbtest.mode=`):

- `mp` — HeightsBeta client: sees everything the server built (blocks, sign text, the pig standing on its floor, sky light and shade), places and breaks blocks above y=127, receives the server's changes, leaves and joins again, dies and respawns, goes to the Nether (128 tall) and back.
- `mpkick` — client without HeightsBeta is disconnected with the HeightsBeta message.
- `mpallowed` — client without HeightsBeta on an `allow` server stays connected and never receives anything above y=127.
- `mpvserver` — HeightsBeta client on a server without HeightsBeta stays 128 tall.

The `mp` mode was run with vanilla, OptiFine HD_G, and DistantBeta + BetaTweaks with OptiFine HD_G and HD_S_G (`EXTRA=full`).
