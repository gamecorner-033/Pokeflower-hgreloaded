package com.pokedaisy.app.companion.data

/**
 * Live Gen 4 (HeartGold / SoulSilver / HeartGold Reloaded) PC Box `.pk4` reader & writer
 * for the PokeFlower Online Hub (Interactive GTS, Wonder Trade, and Link Trade Rooms).
 *
 * Operates via plain DS Main RAM `calls.read()` / `calls.write()` between frames on the
 * emulator thread, so it works on BOTH DSperate and melonDS across Android, iOS, and Desktop.
 */
data class Gen4PcSlot(
    val box: Int,
    val slot: Int,
    val personality: Long,
    val species: Int,
    val form: Int,
    val level: Int,
    val shiny: Boolean,
    val isEgg: Boolean,
    val heldItem: Int,
    val nickname: String,
    val moves: List<Int>,
    val pk4: ByteArray,
)

private const val GEN4_PK4_SIZE = 0x88
private const val GEN4_SLOTS_PER_BOX = 30
private const val GEN4_BOX_STRIDE = 0x1000L
private const val MAIN_RAM_LO = 0x02000000L
private const val MAIN_RAM_HI = 0x023E0000L

private fun rU8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
private fun rU16(b: ByteArray, o: Int): Int = rU8(b, o) or (rU8(b, o + 1) shl 8)
private fun rU32(b: ByteArray, o: Int): Long =
    rU8(b, o).toLong() or (rU8(b, o + 1).toLong() shl 8) or (rU8(b, o + 2).toLong() shl 16) or (rU8(b, o + 3).toLong() shl 24)

private val BLOCK_ORDERS = arrayOf(
    "ABCD", "ABDC", "ACBD", "ACDB", "ADBC", "ADCB",
    "BACD", "BADC", "BCAD", "BCDA", "BDAC", "BDCA",
    "CABD", "CADB", "CBAD", "CBDA", "CDAB", "CDBA",
    "DABC", "DACB", "DBAC", "DBCA", "DCAB", "DCBA",
)

private data class HgssPcRamLayout(
    val pcOff: Long,
    val boxCount: Int,
    val modifiedFlagsOff: Long,
)

private fun pcRamLayoutFor(cfg: Gen4Config): HgssPcRamLayout? = when {
    cfg === GEN4_HGRELOADED || cfg === GEN4_HEARTFELT_GOLD -> HgssPcRamLayout(
        pcOff = 0x10000L,
        boxCount = 30,
        modifiedFlagsOff = 0x1E004L,
    )
    cfg.kantoBadgesOff >= 0 && cfg !== GEN4_ORIGIN_HEARTGOLD -> HgssPcRamLayout(
        pcOff = 0xF700L,
        boxCount = 18,
        modifiedFlagsOff = 0x12004L,
    )
    else -> null
}

private fun prngCrypt(src: ByteArray, off: Int, len: Int, seed0: Long): ByteArray {
    val out = ByteArray(len)
    var s = seed0 and 0xFFFFFFFFL
    var i = 0
    while (i + 1 < len) {
        s = (s * 0x41C64E6DL + 0x6073L) and 0xFFFFFFFFL
        val k = ((s ushr 16) and 0xFFFFL).toInt()
        val v = (rU16(src, off + i) xor k) and 0xFFFF
        out[i] = (v and 0xFF).toByte()
        out[i + 1] = ((v ushr 8) and 0xFF).toByte()
        i += 2
    }
    return out
}

private fun decodeBoxSlot(raw: ByteArray, off: Int, box: Int, slot: Int, cfg: Gen4Config): Gen4PcSlot? {
    if (off + GEN4_PK4_SIZE > raw.size) return null
    val personality = rU32(raw, off)
    val decrypted = rU16(raw, off + 4)
    val checksum = rU16(raw, off + 6)
    if (personality == 0L && checksum == 0) return null

    fun validSum(b: ByteArray): Boolean {
        var sum = 0
        for (i in 0 until 0x80 step 2) sum += rU16(b, i)
        return (sum and 0xFFFF) == checksum
    }

    val plain = raw.copyOfRange(off + 8, off + 8 + 0x80)
    val blocks = if (decrypted and 2 != 0) plain.takeIf(::validSum)
    else prngCrypt(raw, off + 8, 0x80, checksum.toLong()).takeIf(::validSum) ?: plain.takeIf(::validSum)
    blocks ?: return null

    val order = BLOCK_ORDERS[(((personality ushr 13) and 0x1F) % 24).toInt()]
    fun blk(c: Char) = order.indexOf(c) * 32
    val a = blk('A')
    val b = blk('B')
    val c = blk('C')
    val d = blk('D')

    val rawSpecies = rU16(blocks, a)
    if (rawSpecies == 0 || rawSpecies > cfg.maxSpecies) return null
    val heldItem = rU16(blocks, a + 2)
    val tid = rU16(blocks, a + 4)
    val sid = rU16(blocks, a + 6)
    val exp = rU32(blocks, a + 8)
    val ivWord = rU32(blocks, b + 0x10)
    val isEgg = ((ivWord ushr 30) and 1L) != 0L
    val flags = rU8(blocks, b + 0x18)
    val form = (flags ushr 3) and 0x1F
    val species = cfg.formSpecies?.invoke(rawSpecies, form) ?: rawSpecies

    val shiny = ((tid xor sid xor ((personality and 0xFFFFL).toInt()) xor ((personality ushr 16).toInt())) < 8)
    val nickname = Gen4Text.name(blocks, c, 11).trim()
    val moves = (0 until 4).map { rU16(blocks, b + it * 2) }.filter { it > 0 }

    // Approximate level from met level / medium-fast exp curve (good for GTS display; actual level is preserved inside pk4!)
    val metLevel = (rU8(blocks, d + 0x1C) and 0x7F).coerceIn(1, 100)
    val estLevel = if (exp > 0L) {
        var lv = 1
        while (lv < 100 && (lv + 1).toLong() * (lv + 1) * (lv + 1) <= exp) lv++
        lv.coerceAtLeast(metLevel)
    } else metLevel

    return Gen4PcSlot(
        box = box,
        slot = slot,
        personality = personality,
        species = species,
        form = form,
        level = estLevel,
        shiny = shiny,
        isEgg = isEgg,
        heldItem = heldItem,
        nickname = nickname,
        moves = moves,
        pk4 = raw.copyOfRange(off, off + GEN4_PK4_SIZE),
    )
}

private fun pcBaseAddr(cfg: Gen4Config, calls: GameCalls): Pair<Long, HgssPcRamLayout>? {
    val layout = pcRamLayoutFor(cfg) ?: return null
    val ptr = rU32(calls.read(cfg.saveDataPtr, 4), 0)
    if (ptr !in MAIN_RAM_LO until MAIN_RAM_HI) return null
    val body = ptr + cfg.bodyOff
    return (body + layout.pcOff) to layout
}

private fun markBoxModified(pcBase: Long, layout: HgssPcRamLayout, box: Int, calls: GameCalls) {
    val addr = pcBase + layout.modifiedFlagsOff
    val cur = rU32(calls.read(addr, 4), 0)
    val next = cur or (1L shl box)
    val out = byteArrayOf(
        (next and 0xFF).toByte(),
        ((next ushr 8) and 0xFF).toByte(),
        ((next ushr 16) and 0xFF).toByte(),
        ((next ushr 24) and 0xFF).toByte(),
    )
    calls.write(addr, out)
}

/** Reads all non-empty PC Box Pokémon from live HG/SS/HGRL RAM. Emu thread, between frames. */
fun readGen4PcOnlineSlots(cfg: Gen4Config, calls: GameCalls): List<Gen4PcSlot> {
    val (pcBase, layout) = pcBaseAddr(cfg, calls) ?: return emptyList()
    val result = ArrayList<Gen4PcSlot>()
    val boxBytes = GEN4_SLOTS_PER_BOX * GEN4_PK4_SIZE
    for (box in 0 until layout.boxCount) {
        val raw = calls.read(pcBase + box * GEN4_BOX_STRIDE, boxBytes)
        if (raw.size < boxBytes) continue
        for (slot in 0 until GEN4_SLOTS_PER_BOX) {
            decodeBoxSlot(raw, slot * GEN4_PK4_SIZE, box, slot, cfg)?.let(result::add)
        }
    }
    return result
}

/**
 * Atomically removes a Pokémon from `[box]:[slot]` after verifying its [expectedPersonality],
 * marks the box dirty so the next in-game Save flushes it, and returns its raw 136-byte `.pk4`.
 */
fun takeGen4PcOnlineSlot(
    cfg: Gen4Config,
    calls: GameCalls,
    box: Int,
    slot: Int,
    expectedPersonality: Long,
): ByteArray? {
    val (pcBase, layout) = pcBaseAddr(cfg, calls) ?: return null
    if (box !in 0 until layout.boxCount || slot !in 0 until GEN4_SLOTS_PER_BOX) return null
    val addr = pcBase + box * GEN4_BOX_STRIDE + slot * GEN4_PK4_SIZE
    val raw = calls.read(addr, GEN4_PK4_SIZE)
    if (raw.size < GEN4_PK4_SIZE || rU32(raw, 0) != expectedPersonality) return null
    if (!calls.write(addr, ByteArray(GEN4_PK4_SIZE))) return null
    markBoxModified(pcBase, layout, box, calls)
    return raw.copyOf(GEN4_PK4_SIZE)
}

/**
 * Places a 136-byte `.pk4` into the first empty PC Box slot (or [preferBox]/[preferSlot] if free),
 * marks the box dirty for in-game Save, and returns `(box, slot)` or null if all boxes are full.
 */
fun placeGen4PcOnlineMon(
    cfg: Gen4Config,
    calls: GameCalls,
    pk4: ByteArray,
    preferBox: Int = -1,
    preferSlot: Int = -1,
): Pair<Int, Int>? {
    if (pk4.size < GEN4_PK4_SIZE) return null
    val (pcBase, layout) = pcBaseAddr(cfg, calls) ?: return null
    val data = pk4.copyOf(GEN4_PK4_SIZE)

    fun isEmptyAt(addr: Long): Boolean {
        val head = calls.read(addr, 8)
        return head.size >= 8 && head.all { it.toInt() == 0 }
    }

    if (preferBox in 0 until layout.boxCount && preferSlot in 0 until GEN4_SLOTS_PER_BOX) {
        val addr = pcBase + preferBox * GEN4_BOX_STRIDE + preferSlot * GEN4_PK4_SIZE
        if (isEmptyAt(addr) && calls.write(addr, data)) {
            markBoxModified(pcBase, layout, preferBox, calls)
            return preferBox to preferSlot
        }
    }

    val boxBytes = GEN4_SLOTS_PER_BOX * GEN4_PK4_SIZE
    for (box in 0 until layout.boxCount) {
        val raw = calls.read(pcBase + box * GEN4_BOX_STRIDE, boxBytes)
        if (raw.size < boxBytes) continue
        for (slot in 0 until GEN4_SLOTS_PER_BOX) {
            val off = slot * GEN4_PK4_SIZE
            if ((0 until 8).all { raw[off + it].toInt() == 0 }) {
                val addr = pcBase + box * GEN4_BOX_STRIDE + off
                if (calls.write(addr, data)) {
                    markBoxModified(pcBase, layout, box, calls)
                    return box to slot
                }
            }
        }
    }
    return null
}
