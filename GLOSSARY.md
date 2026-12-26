# SneakyGroundItems

Presentation terminology for player-placed ground items. Existing ground-item and commerce terminology is recorded in [CONTEXT.md](CONTEXT.md).

## Language

**Ground-item label**:
Temporary text describing a ground item's current sale, payment or stolen status, or the name of a showoff-locked item. It is derived from the ground item and has no independent state. It sits 0.25 blocks out from the item, or just above the model's top when the model reaches further: the plugin measures every CraftEngine item that has a blueprint from `plugins/CraftEngine/resources` (re-read every five minutes, changed files only). Items without a blueprint keep 0.25. An item that stands up (`grounditem_stand`) has its label above the height it gives.
_Avoid_: Companion text, persistent label
