package com.pokedaisy.app.companion.data

import kotlin.concurrent.Volatile
import okio.Path

/**
 * Pokémon HeartGold Reloaded: an hg-engine build over US HeartGold (IPKE rev 0) carrying a rebuild-proof `"HGRL"`
 * signature in `bytereplacement` at ARM9 offset `0x0C88`.
 *
 * Unlike Heartfelt Gold, HeartGold Reloaded keeps:
 * - ARM9 `gIconPalTable` pointer at `+0x74408` pointing into overlay 129;
 * - Overlay 130 `TypeEffectivenessTable` with Fairy (type 9);
 * - Per-species learnset members in `/a/0/3/3` (`{u16 move, u16 level}` pairs terminated by `0xFFFF`);
 * - 1-byte ability IDs at `+0x16` and `+0x17` + TM/HM bits at `+0x1C..+0x2B` in `/a/0/0/2`, with hidden abilities in
 *   `/a/0/2/8` member 7;
 * - Vanilla 32-bit experience in saved `PokemonDataBlockA`.
 */
object HgReloaded {
    const val CODE = "IPKE"
    const val REV = 0
    const val MAGIC = "HGRL"

    /** Signature offset relative to ARM9 RAM start (`0x02000000`), placed over unused DWC_LOBBY tag via `bytereplacement`. */
    const val MAGIC_ARM9_OFFSET = 0x0C88L

    /** ARM9 word storing the RAM pointer to `gIconPalTable` in overlay 129 (`armips/asm/icons.s`). */
    const val ICON_PAL_PTR_ARM9_OFFSET = 0x74408L
    const val ICON_PAL_OVERLAY = 129
    const val TYPE_CHART_OVERLAY = 130

    /** Map headers (`gMapHeaders`) relative to ARM9 start: 540 entries of 24 bytes, first byte = `/a/0/3/7` bank. */
    const val MAP_HEADERS_ARM9_OFFSET = 0xF6BE0L
    const val MAP_HEADER_COUNT = 540

    const val HIDDEN_ABILITIES_FILE = "/a/0/2/8"
    const val HIDDEN_ABILITIES_MEMBER = 7

    /** Last personal/species ID (1364 records: 0..1363; `NdsArt` clamps further to archive size when reading). */
    const val LAST_SPECIES = 1363

    /** National Dex count (`1..493` directly, then `+50` shift for Victini 544 .. Pecharunt 1075). */
    const val LAST_NATIONAL = 1025
    const val NATIONAL_SHIFT = 50
    const val LAST_NATIONAL_SPECIES = LAST_NATIONAL + NATIONAL_SHIFT

    /** No.[national]'s species id, or 0. */
    fun speciesOf(national: Int): Int = when (national) {
        in 1..493 -> national
        in 494..LAST_NATIONAL -> national + NATIONAL_SHIFT
        else -> 0
    }

    /** [species]' National Dex number, or 0 (an egg, a form). */
    fun nationalOf(species: Int): Int = when (species) {
        in 1..493 -> species
        in 494 + NATIONAL_SHIFT..LAST_NATIONAL_SPECIES -> species - NATIONAL_SHIFT
        else -> 0
    }

    /** Whether [read] (cart offset, length) is an HeartGold Reloaded build carrying the `"HGRL"` ARM9 signature. */
    fun matches(read: (Long, Int) -> ByteArray?): Boolean {
        val h = read(0L, 0x60)?.takeIf { it.size == 0x60 } ?: return false
        if (asciiString(h, 0x0C, 4) != CODE || (h[0x1E].toInt() and 0xFF) != REV) return false
        val arm9Off = u32le(h, 0x20)
        val sig = read(arm9Off + MAGIC_ARM9_OFFSET, 4)?.takeIf { it.size == 4 } ?: return false
        return asciiString(sig, 0, 4) == MAGIC
    }

    /** [matches] on a plain ROM file. */
    fun matches(rom: Path): Boolean = runCatching { withRomFile(rom) { matches(it.cartReader()) } }.getOrDefault(false)

    class Data(
        val speciesTypes: Map<Int, SpeciesTypes>,
        val moveData: Map<Int, MoveInfo>,
        val moveCategories: Map<Int, Int>,
        val typeChart: Map<Int, Int>,
        val wildRates: IntArray = IntArray(0),
    )

    @Volatile var data: Data? = null

    /** English type names by its ids: Gen 4's, Fairy in "???"'s place (index 9). */
    val typeNames: Map<Int, String> = typeNamesGlazed
}
