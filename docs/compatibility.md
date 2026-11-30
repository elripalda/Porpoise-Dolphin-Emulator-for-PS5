# Porpoise compatibility list

How GameCube and Wii games run in Porpoise on PS5, from players' reports. Porpoise shows the same note at the top of a game's Auto Boost settings.

A three-character ID covers every region of a game. To add or correct a game, open an [issue](https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/issues) or use Report This Game in Porpoise.

Made from `data/compat.ini` by `tools/make-compat-page.py`; edit that file, not this page.

| Game | ID | Status | Notes | Checked on | Issue |
|---|---|---|---|---|---|
| Mario Kart Wii | RMC | Playable | A sound speed-up every few seconds was reported on 2.x; 3.0 holds games to their own rate. Tell us if it's still there. | 3.0 | [#20](https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/issues/20) |
| Mario Superstar Baseball | GYQ | Playable | About 45 fps at 100% emulated CPU; Auto Boost's 80% runs it at about 50. | 4.5 |  |
| Pokémon XD: Gale of Darkness | GXX | Playable | The sound can crackle. Auto Boost keeps more of it ready, which smooths it out. | 4.5 |  |
| Zack & Wiki: Quest for Barbaros' Treasure | R5W | Playable | The pointer reaches the whole screen since 4.5 (the top quarter was out of reach before). | 4.5 | [#21](https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/issues/21) |
| Punch-Out!! | R7P | Runs slow | Reported at about 16 fps on 2.x. Auto Boost now sets 720p with Dynamic Resolution. | 5.0 | [#31](https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/issues/31) |
| WWE Day of Reckoning 2 | GW2 | Runs slow | Slow on PS5 as it is. Auto Boost sets 720p with Dynamic Resolution, keeps EFB copies on the GPU and decodes textures there; a few effects may look different. | 4.5 |  |
| Phantasy Star Online Episode III: C.A.R.D. Revolution | GPS | Doesn't work | Black screen after its loading screen (reported on 3.x and 4.0). Still being looked at. | 4.0 | [#26](https://github.com/elripalda/Porpoise-Dolphin-Emulator-for-PS5/issues/26) |

7 games: 4 playable, 2 runs slow, 1 doesn't work.
