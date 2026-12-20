# Asset credits

## Young Kitsune Dagger
- Creator/source: FrenchKrab, [mc-blockbench-models](https://github.com/FrenchKrab/mc-blockbench-models)
- Original file: `tools/young_kitsune_dagger.bbmodel`
- License: [Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/)
- Included file: `assets/models/source/young_kitsune_dagger.bbmodel`
- Changes: the source is included unchanged as an editable reference. The two in-game Shadow Dagger item models are hand-authored for this project and use vanilla block textures.

## Soulfire (Boss) visual reference
- Creator: @polyjo, [Soulfire (Boss)](https://blockbenchworkshop.com/model/polyjo/soulfire-boss)
- License: CC BY 4.0
- Changes: used as a visual reference only. The original .bbmodel download endpoint was not available to the build environment, so that third-party file is not redistributed. The in-game Void Overlord silhouette is hand-authored in `resource-pack/assets/smp/models/entity/void_overlord.json`.

## Runtime model approach
The resource pack uses Minecraft 1.21.11 item definitions and vanilla ItemDisplay entities. The boss uses an invisible Wither Skeleton for AI and hit detection, with a custom 3D ItemDisplay model following it. No ModelEngine or paid plugin is required.


## Chronomancer models
- Chronomancer sword and Time Archivist boss models are original block-model JSON authored for this project, using vanilla Minecraft block textures.
