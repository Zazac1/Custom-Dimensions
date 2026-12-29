<p align="center">
  <img src="docs/media/banner.png" width="640" alt="Custom Dimensions">
</p>

# Custom Dimensions

Design Minecraft dimensions in game, inspect their native generation settings and export a datapack. Start with an existing dimension or make a copy with a new identifier. Keep experiments in a global library or organize them by local world.

[Modrinth project](https://modrinth.com/mod/custom-dimensions-mod) · [Report an issue](https://github.com/Zazac1/Custom-Dimensions/issues) · [Changelog](CHANGELOG.md) · [MIT license](LICENSE)

**Development build 0.1.0-beta.20+26.3** on `fabric/26.3`. The [first beta submitted to Modrinth](https://modrinth.com/mod/custom-dimensions-mod/version/Di15tRr9) is an earlier build. Its listing may be unavailable during review. The workflow and screenshots below describe the source in this repository.

## Compatibility

| Minecraft Java Edition | Loader | Java | Required API | Source |
| --- | --- | --- | --- | --- |
| 26.3 | Fabric Loader 0.20.1+ | 25+ | Fabric API 0.165.0+26.3 or compatible later 26.3 build | [fabric/26.3](https://github.com/Zazac1/Custom-Dimensions/tree/fabric/26.3) |

Mod Menu is optional. Custom Biomes is also optional and can provide biome identifiers through a V1 export. Custom Dimensions works on its own. English (US and UK), French and Spanish translations are included.

## Install and open

1. Set up a Minecraft 26.3 client with [Fabric Loader](https://fabricmc.net/use/installer/) and [Fabric API](https://modrinth.com/mod/fabric-api).
2. Put the matching Custom Dimensions mod JAR in the instance's `mods` directory. Leave the sources JAR out. To run the development version, build it from this branch.
3. Launch Minecraft. Use the Custom Dimensions shortcut on the title screen, or open the mod configuration through [Mod Menu](https://modrinth.com/mod/modmenu) if installed. Opening it from singleplayer pause locks the target to that save.

## Try a forest dimension

1. Select the global library and choose **Create a dimension**. Give the copy a unique ID such as `example:forest`. A replacement instead keeps the original ID and can change generation in that dimension.
2. Keep the Overworld template. Under **Biomes**, choose a fixed source and `minecraft:forest`. Use the preview to check the generator, terrain and biome. It shows data and reference status. Open the relevant singleplayer world to confirm registry entries that appear as offline candidates.
3. Choose **Add to library**, then **Save** to write the local library. Until you save, you can undo the last change. Use **?** for help or run the eight-step guide on a separate example.
4. Choose **Export datapack** in the editor for one draft or export the whole working list from Home. Find the ZIP in `exports/customdimensions`. Use project JSON to exchange editable projects. Import a Custom Biomes V1 ZIP to list external IDs while working offline.
5. Close a **copy of your world**. Install the datapack and its dependencies in that test instance, placing the ZIP in the copy's `datapacks` directory. Reopen the copy and check the result before using it elsewhere.

Saving or exporting never installs a pack into a selected world. Existing chunks are not regenerated. External biome definitions must be supplied separately. This editor provides no remote administration, automatic pack installation or working portals.

## In-game screenshots

| Home without Custom Biomes | Dimension catalog |
| --- | --- |
| ![Home showing the global library and editor actions](docs/media/home.png) | ![Catalog and Overworld template preview](docs/media/catalog.png) |

![Guided example showing a fixed forest biome and the native generation preview](docs/media/guide.png)

These images come from isolated Fabric 26.3 test profiles. The guide uses a sample project. It never writes a dimension or exports a pack.

## Build and test

Use JDK 25 and Python 3.10+ with the standard library. The included Gradle wrapper resolves Loom and Minecraft dependencies. The build generates the native starter catalog locally from Loom's 26.3 common JAR. Use `-PpythonExecutable=python3` if needed.

```sh
./gradlew build -PsmokeValidation compileSmokeJava --max-workers=1
python validation/verify-artifact.py
```

On Windows use `.\gradlew.bat`. The playable JAR is under `build/libs`. The artifact check covers translations, entry points, branding, isolation of smoke tests and source parity.

The optional PowerShell 7 test harness uses offline Gradle caches and creates isolated profiles in the checkout. For example, run `./test-environment.ps1 -Mode GuideUS` to exercise the invitation, checkpoints, help and compact layout. Server tests prepare a local test server with the Minecraft EULA marked accepted. Run these only if you agree to the [Minecraft EULA](https://www.minecraft.net/eula). Run `Server` before `Editor -Packaged` or `GenerationServer` to prepare a disposable world. Combined tests additionally require the corresponding partner artifacts. Test profiles and distribution JARs are excluded from Git.

For bug reports, include the build, loader, GUI scale, reproduction steps and relevant redacted errors. Keep your saves and private configuration local.

## Credits

Created by Zazac1. The mod code and Custom family resources use the [MIT license](LICENSE). The Gradle wrapper is distributed under its own Apache 2.0 terms. Minecraft and its assets belong to their respective owners. This is an unofficial project, unaffiliated with Mojang or Microsoft.
