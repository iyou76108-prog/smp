# Model and asset credits

## Dagger reference
- **Bambo Dagger** by **@himine**, Blockbench Workshop.
- Source: https://blockbenchworkshop.com/ru/model/himine/simple-dagger
- License: Creative Commons Attribution 4.0 (CC BY 4.0).
- The model is a reference for the dagger silhouette. Any adapted/embedded asset must retain this attribution and note modifications.
- License: https://creativecommons.org/licenses/by/4.0/

## Boss model reference
- **Hornbreaker Minotaur** by **@yair**, Blockbench Workshop.
- Source: https://blockbenchworkshop.com/model/yair/hornbreaker-minotaur
- License: Creative Commons Attribution 4.0 (CC BY 4.0).
- This is a rigged, animated Blockbench boss model (6 animation clips). It is not the final Void Overlord design; use only if adapted with attribution and modifications recorded.
- License: https://creativecommons.org/licenses/by/4.0/

## Implementation note
Purpur plugins cannot directly replace arbitrary vanilla entity geometry on their own. The boss visual in this project uses a resource-pack item model displayed by an ItemDisplay, while the invisible server-side mob supplies AI, hitbox, targeting and damage. ModelEngine is not required for this approach.
