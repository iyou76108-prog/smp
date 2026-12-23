# AWP model files for AI tools

## Files
- `AWP_AI_SOURCE_FOR_AI.bbmodel` — editable Blockbench source. Preserves 94 cube elements, part names, group structure, and embedded 256×64 PNG atlas.
- `AWP_AI_EXPORT_FOR_AI.glb` — textured glTF 2.0 binary export with the PNG atlas embedded.

## Export details
- Original source: `New Model.bbmodel`
- Geometry: 94 cube elements; 564 textured quad faces in the GLB
- Texture atlas: 256×64 pixels, embedded in both files
- GLB: one combined textured mesh
- Coordinates: Y-up; centered on X/Z; lowest point at Y=0; source units scaled by 1/16

Use the `.glb` for tools that accept glTF 2.0 and visual inspection. Use the `.bbmodel` to edit individual components in Blockbench. The Blockbench source is authoritative for part names and editable group structure.

These are interchange/reference assets. They do not replace Minecraft Java item model or resource-pack files.
