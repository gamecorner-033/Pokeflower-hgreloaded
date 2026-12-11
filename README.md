# PokeFlower

**PokeFlower** is a custom GPL-3.0 Nintendo DS / GBA / GBC emulator and live companion app forked from [**PokeDaisy**](https://gitlab.com/pokedaisy/pokedaisy) (`v1.7.1-beta.1`), built for **Pokémon HeartGold Reloaded** and **Pokémon Boundless Black 2** with a shared multi-game **Online Hub**, **Cross-Game GTS & Trading**, and a **PokeCharms-style Trainer Card Studio**.

- **Discord Community:** <https://discord.gg/A7yHJXAQbS>
- **HeartGold Reloaded on HackDex:** <https://www.hackdex.app/hack/hg-reloaded>
- **HeartGold Reloaded ROM Repo:** <https://github.com/gamecorner-033/Heartgold-Reloaded>

---

## Key Features

### Multi-Game Online Hub (`150.136.49.161`)
- **HeartGold Reloaded & Boundless Black 2 (`v1.0.9` / `v1.0.10`) Connected:** Both flagship Gen 1–9 DS ROM hacks connect to the live PokeFlower Online Hub.
- **Native Online Battles (`PFB1`):** Play online battles in HeartGold Reloaded directly through PokeFlower across Android, iOS, and handhelds (with DSperate, BananaDS, and melonDS support), plus custom WFC DNS (`150.136.49.161`) for hardware and standard emulators.
- **Per-Game & Combined Leaderboards:** Filter rankings by **HGRL**, **BB2**, or **ALL** across Badges, Battle Wins, Pokédex Caught, Playtime, and Trades — with automatic Gym Clear team recording.
- **Cross-Game GTS, Wonder Trade & Link Trade Rooms:** Trade Pokémon directly between **HeartGold Reloaded (Gen 4 `PK4`)** and **Boundless Black 2 (Gen 5 `PK5`)** — PokeFlower automatically converts species, forms, stats, moves, and text encodings between Gen 4 and Gen 5 and places received Pokémon directly into your live PC Box.
- **Linked Trainer Profiles:** Your HeartGold Reloaded and Boundless Black 2 saves automatically link under one PokeFlower account, with **Trainer Tabs** inside profiles to view each game's stats, badges, party, and gym-clear teams.

### PokeCharms-Style Trainer Card Studio
- **Live Visual Trainer Cards:** View and customize your Trainer Card right inside the Online Hub (**CARD** / **EDIT CARD**), synced live so other players see your custom card in Lobby and Leaderboards.
- **Full Customization:** 4 card templates (`HGSS`, `BW2`, `HOLO`, `RETRO`), 12 elemental/regional themes, 9 trainer avatars (with future-proof hooks for in-game player sprite selectors), 10 trainer classes, 18 favorite type badges, and a custom motto.
- **Verified Live Data:** Automatically displays your real party sprites (including Shiny `★` palettes), verified 16-Badge Case (Johto+Kanto or Unova+Johto), milestone Card Stars, and battle/trade records.

### Flagship ROM Hack Support & Companion QoL
- **Rebuild-Proof HeartGold Reloaded Support (`HGRL`):** Automatically detects HeartGold Reloaded builds via the embedded `HGRL` ARM9 marker and reads Gen 1–9 species, forms, moves, learnsets, items, icon palettes (`OV 129`), and Fairy-updated type chart (`OV 130`) dynamically from the ROM.
- **Boundless Black 2 (`v1.0`, `v1.0.8`, `v1.0.9`, `v1.0.10`):** Full 1,025-species National Dex, 18-type Fairy chart, Unova + Johto 512px Town Map, 1 MB save support (including DSperate), and live PC Box sync.
- **Multiple DS Cores & QoL:** Choose between **DSperate**, **BananaDS**, and **melonDS**; includes **STEADY 1x fast-forward music + 1x SFX/cry mixer**, **Instant Text**, **2x Battle Speed**, **Auto Battle Text**, and full **Save Editor** support.
- **Handheld-First UI:** D-pad category rail navigation (`UP/DOWN` stays strictly on categories, `LEFT/RIGHT` switches between categories and settings), resizable floating companion window (`Normal` / `Wide` / `Full Screen`), and scrollable small-screen dialogs & Online Hub panes.

---

## Downloads & Supported Devices

Download builds from the [**Releases**](https://github.com/gamecorner-033/Pokeflower-hgreloaded/releases) page:

- **Android:** `PokeFlower-<version>.apk` (side-by-side install with separate app ID `com.pokeflower.hgreloaded`).
- **iOS:** Unsigned `.ipa` (sideload via AltStore / SideStore / TrollStore).
- **Windows:** `PokeFlower-<version>-windows-x86_64.zip` (extract and run `PokeFlower.exe`).
- **Nintendo 3DS Note:** The `3ds/` homebrew target is for GB / GBC / GBA only and does not run `.nds` games. On 3DS, play HeartGold Reloaded or Boundless Black 2 natively via **TWiLight Menu++ / nds-bootstrap** — `.sav` files are cross-compatible with PokeFlower.

---

## Attribution & License

PokeFlower is free software licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [`LICENSE`](LICENSE) and [`NOTICE`](NOTICE).

- **Upstream project:** PokeDaisy by its contributors — <https://gitlab.com/pokedaisy/pokedaisy>
- **HeartGold Reloaded (`hg-engine`):** <https://github.com/gamecorner-033/Heartgold-Reloaded>
- **Third-party emulator cores & libraries:** See `licenses/` and [`NOTICE`](NOTICE).
