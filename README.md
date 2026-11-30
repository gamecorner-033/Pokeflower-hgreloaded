# PokeFlower (Pokémon HeartGold Reloaded Edition)

**PokeFlower** is a custom GPL-3.0 fork of [**PokeDaisy**](https://gitlab.com/pokedaisy/pokedaisy) (`v1.7.0-beta.1`), built specifically for **Pokémon HeartGold Reloaded** (`hg-engine` + custom WFC builds).

## Features

- **Rebuild-proof ROM detection (`HGRL` signature):** Every ROM compiled from [`Heartgold-Reloaded`](https://github.com/gamecorner-033/Heartgold-Reloaded) embeds an `"HGRL\x01\x00\x00\x00"` marker at ARM9 offset `0x0C88` (`0x4C88` in standard builds) via `bytereplacement`. PokeFlower detects HeartGold Reloaded from that marker and reads all Pokémon, moves, learnsets, evolutions, items, icon palettes (`OV 129`), and Fairy-updated type chart (`OV 130`) dynamically from the ROM — so future `make` or DSPRE edits work automatically with zero SHA-1 updates.
- **Side-by-side Android install (`com.pokeflower.hgreloaded`):** Uses a separate Android package ID and `pokeflower://coop` deep link so you can install PokeFlower alongside upstream PokeDaisy without conflicts.
- **Windows desktop build (`PokeFlower.exe`):** Full Windows SDL2 + libretro DS companion (Party with Fairy types/effectiveness, Bag, Map/Pokégear, Expanded National Pokédex up to Pecharunt + custom forms, Level-up Learnsets, Evolutions, and HUD).
- **Android Companion & Save Editor:** Supports expanded Pokédex (through Pecharunt), custom stats/learnsets/evolutions, expanded item bag, Party HUD, Repel HUD, Move Advice, and full Save Editor support.

## Downloads & Supported Devices

Download builds from the [**Releases**](https://github.com/gamecorner-033/Pokeflower-hgreloaded/releases) page:

- **Android:** `PokeFlower-<version>.apk` (install directly; separate app ID `com.pokeflower.hgreloaded`).
- **Windows:** `PokeFlower-<version>-windows-x86_64.zip` (extract and run `PokeFlower.exe`).
- **Nintendo 3DS note:** PokeDaisy's `3ds/` homebrew target (`PokeDaisy.cia` / `.3dsx`) is for Game Boy / Game Boy Color / Game Boy Advance only and does **not** run `.nds` games. On 3DS, play Pokémon HeartGold Reloaded natively with **TWiLight Menu++ / nds-bootstrap** — its `.sav` files are cross-compatible with PokeFlower on Android and Windows.

## Attribution & License

PokeFlower is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).

- **Upstream project:** PokeDaisy by its contributors — <https://gitlab.com/pokedaisy/pokedaisy> (originally forked from upstream v1.7.0-beta.1).
- **ROM hack repo:** Pokémon HeartGold Reloaded (`hg-engine`) — <https://github.com/gamecorner-033/Heartgold-Reloaded>
- **Third-party emulator cores & libraries:** See `licenses/` and [`NOTICE`](NOTICE).
