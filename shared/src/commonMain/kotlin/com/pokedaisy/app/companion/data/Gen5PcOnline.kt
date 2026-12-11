package com.pokedaisy.app.companion.data

/**
 * Live Gen 5 (Black 2 / White 2 / Boundless Black 2) PC Box `.pk5` reader & writer
 * for the PokeFlower Online Hub (Cross-Game GTS, Wonder Trade, Link Trade Rooms, and PokeBank).
 *
 * Operates via DS Main RAM `calls.read()` / `calls.write()` on the emulator thread against
 * the live save image ([gen5Image]), where boxes sit at `+0x400 + box * 0x1000` (24 boxes x 30 slots x 136 bytes).
 */
private const val GEN5_PK5_SIZE = 0x88
private const val GEN5_SLOTS_PER_BOX = 30
private const val GEN5_BOX_COUNT = 24
private const val GEN5_BOXES_OFF = 0x400L
private const val GEN5_BOX_STRIDE = 0x1000L

private fun r5U8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
private fun r5U16(b: ByteArray, o: Int): Int = r5U8(b, o) or (r5U8(b, o + 1) shl 8)
private fun r5U32(b: ByteArray, o: Int): Long =
    r5U8(b, o).toLong() or
        (r5U8(b, o + 1).toLong() shl 8) or
        (r5U8(b, o + 2).toLong() shl 16) or
        (r5U8(b, o + 3).toLong() shl 24)

private fun decodeGen5BoxSlot(raw: ByteArray, off: Int, box: Int, slot: Int, cfg: Gen5Config): Gen4PcSlot? {
    if (off + GEN5_PK5_SIZE > raw.size) return null
    val slice = raw.copyOfRange(off, off + GEN5_PK5_SIZE)
    val sourceGame = if (cfg.isBoundless) HubGameId.BOUNDLESS_BLACK2 else HubGameId.BOUNDLESS_BLACK2
    val mon = CrossGameMon.decodePk5(slice, sourceGame) ?: return null
    if (mon.nationalSpecies <= 0) return null
    val level = mon.metLevel.coerceIn(1, 100)
    return Gen4PcSlot(
        box = box,
        slot = slot,
        personality = mon.personality,
        species = mon.nationalSpecies,
        form = mon.form,
        level = level,
        shiny = mon.shiny,
        isEgg = mon.isEgg,
        heldItem = mon.heldItem,
        nickname = mon.nickname.ifBlank { speciesName(mon.nationalSpecies) },
        moves = mon.moves.filter { it > 0 },
        pk4 = slice,
    )
}

/** Reads all non-empty PC Box Pokémon from live Gen 5 (Black 2 / Boundless Black 2) RAM. Emu thread, between frames. */
fun readGen5PcOnlineSlots(cfg: Gen5Config, calls: GameCalls): List<Gen4PcSlot> {
    val img = gen5Image({ a, n -> calls.read(a, n) }, cfg)
    if (img < 0) return emptyList()
    val result = ArrayList<Gen4PcSlot>()
    val boxBytes = GEN5_SLOTS_PER_BOX * GEN5_PK5_SIZE
    for (box in 0 until GEN5_BOX_COUNT) {
        val raw = calls.read(img + GEN5_BOXES_OFF + box * GEN5_BOX_STRIDE, boxBytes)
        if (raw.size < boxBytes) continue
        for (slot in 0 until GEN5_SLOTS_PER_BOX) {
            decodeGen5BoxSlot(raw, slot * GEN5_PK5_SIZE, box, slot, cfg)?.let(result::add)
        }
    }
    return result
}

/**
 * Atomically removes a Pokémon from `[box]:[slot]` in live Gen 5 PC RAM after verifying [expectedPersonality],
 * returning its raw 136-byte `.pk5`.
 */
fun takeGen5PcOnlineSlot(
    cfg: Gen5Config,
    calls: GameCalls,
    box: Int,
    slot: Int,
    expectedPersonality: Long,
): ByteArray? {
    val img = gen5Image({ a, n -> calls.read(a, n) }, cfg)
    if (img < 0) return null
    if (box !in 0 until GEN5_BOX_COUNT || slot !in 0 until GEN5_SLOTS_PER_BOX) return null
    val addr = img + GEN5_BOXES_OFF + box * GEN5_BOX_STRIDE + slot * GEN5_PK5_SIZE
    val raw = calls.read(addr, GEN5_PK5_SIZE)
    if (raw.size < GEN5_PK5_SIZE || r5U32(raw, 0) != expectedPersonality) return null
    if (!calls.write(addr, ByteArray(GEN5_PK5_SIZE))) return null
    return raw.copyOf(GEN5_PK5_SIZE)
}

/**
 * Places a 136-byte `.pk5` into the first empty Gen 5 PC Box slot (or [preferBox]/[preferSlot] if free),
 * returning `(box, slot)` or null if all 24 boxes are full.
 */
fun placeGen5PcOnlineMon(
    cfg: Gen5Config,
    calls: GameCalls,
    pk5: ByteArray,
    preferBox: Int = -1,
    preferSlot: Int = -1,
): Pair<Int, Int>? {
    if (pk5.size < GEN5_PK5_SIZE) return null
    val img = gen5Image({ a, n -> calls.read(a, n) }, cfg)
    if (img < 0) return null
    val data = pk5.copyOf(GEN5_PK5_SIZE)

    fun isEmptyAt(addr: Long): Boolean {
        val head = calls.read(addr, 8)
        return head.size >= 8 && head.all { it.toInt() == 0 }
    }

    if (preferBox in 0 until GEN5_BOX_COUNT && preferSlot in 0 until GEN5_SLOTS_PER_BOX) {
        val addr = img + GEN5_BOXES_OFF + preferBox * GEN5_BOX_STRIDE + preferSlot * GEN5_PK5_SIZE
        if (isEmptyAt(addr) && calls.write(addr, data)) {
            return preferBox to preferSlot
        }
    }

    val boxBytes = GEN5_SLOTS_PER_BOX * GEN5_PK5_SIZE
    for (box in 0 until GEN5_BOX_COUNT) {
        val raw = calls.read(img + GEN5_BOXES_OFF + box * GEN5_BOX_STRIDE, boxBytes)
        if (raw.size < boxBytes) continue
        for (slot in 0 until GEN5_SLOTS_PER_BOX) {
            val off = slot * GEN5_PK5_SIZE
            if ((0 until 8).all { raw[off + it].toInt() == 0 }) {
                val addr = img + GEN5_BOXES_OFF + box * GEN5_BOX_STRIDE + off
                if (calls.write(addr, data)) {
                    return box to slot
                }
            }
        }
    }
    return null
}
