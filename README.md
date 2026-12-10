# Minecraft Heights Beta
Minecraft Beta 1.7.3 ModLoader single player and server mod that increases build height to 255 in the Overworld.
## Disclaimer
This mod was made with Claude Sonnet 5.5. 

HeightsBeta does not modify your world's data. Instead it creates a fresh folder inside of your world called HeightsBeta, where it stores all chunk data instead. Opening the world without the mod will simply not load the terrain above y-level 127.
## Installation
### Single player:
**Requires** Risugami's [ModLoader](https://mcarchive.net/mods/modloader?gvsn=b1.7.3) to be installed.
1. Download "HeightsBeta-b1.7.3.jar".
2. Place the jar in the .minecraft\mods\ folder.
3. Done.

### Multiplayer:
**Requires** Risugami's [ModLoader](https://mcarchive.net/mods/modloader?gvsn=b1.7.3) and [ModLoaderMP](https://mcarchive.net/mods/modloadermp?gvsn=b1.7.3).
1. Both "ModLoader" and "ModLoaderMP 1.7.3 Unofficial v2" must be installed on the client.
2. Install "ModLoaderMp 1.7.3 Unofficial **Server** v2" on the server (extract the ModLoader's .zip contents into the minecraft_server.jar).
3. Download "server_HeightsBeta-b1.7.3.jar".
4. Place the jar in the [server]\mods\ folder.
5. Single player HeightsBeta mod is required to view terrain above y-level 127 on the server.
6. Done.

## Features
Extends the maximum build distance up to y-level 255 in the Overworld. Does not affect terrain generation, except for cases where the tops of tree would normally be cut off. Nether is untouched.

All generated terrain is stored separately inside your world's folder in a HeightsBeta folder. Since this mod does not touch any of your world files, you can safely remove this mod, and your world will still load (just without any of the blocks above y-level 127.
## Config
You can find the mod's config file "HeightsBeta.config" in the ".minecraft\config\\" folder after launching the game; or in the "[server]\config\\" after launching the server. Any changes made to the file require a game/server restart.
## Compatibility
- Compatible with [OptiFine_HD_G](https://mcarchive.net/mods/optifine?gvsn=b1.7.3), and [OptiFine_HD_S_G](https://optifine.net/adloadx?f=beta_OptiFine_1.7.3_HD_S_G.zip) for beta 1.7.3.
- Compatible with BetaTweaks 1.2.2
- Compatible with my other mods: [RedstoneRefresh](https://github.com/Asothin/RedstoneRefresh), and [DistantBeta](https://github.com/Asothin/MinecraftDistantBeta).
- The mod should accept most blocks from various mods, but I can't guarantee compatibility, especially at y-level 127 (Vanilla's old maximum height, that normally only accepts specific blocks).
## Limitations
Turning the mod off with a door or extended piston placed at y-level 127-128, will leave only half of the block on world load.
