# Shared shader lists

Porpoise downloads the lists in `v9/` (Dolphin's per-game `<ID>.uidcache`,
`GX_PIPELINE_UID_VERSION` 9) once a day with the covers, for the games in a
player's library, and merges each into the game's own list when the game
starts. Dolphin then builds those shaders before they're drawn, so the game
doesn't stutter the first time it's played (`src/porpoise_shaderlists.hpp`).

Players give theirs with **Settings > About > Share Shader Lists**, which
copies them to a USB drive (`Porpoise Shader Lists`). To add what comes in:

    python3 tools/merge-shader-lists.py path/to/their/folder [more folders...]

It checks each file, merges it into `v9/<ID>.uidcache` (records it lacks are
added) and rewrites `v9/index.txt`. Commit the result to Main.

When the pinned Dolphin changes `GX_PIPELINE_UID_VERSION` or the record size
(566 bytes for version 9), lists go in a new folder (`v10/`) and
`src/porpoise_shaderlists.hpp` follows.
