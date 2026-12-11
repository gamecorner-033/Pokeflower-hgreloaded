package com.pokedaisy.app.companion.data

/**
 * Universal cross-game Pokémon record (`PFMon`) and Gen 4 (`PK4`) <-> Gen 5 (`PK5`) converter
 * for the PokeFlower Online Hub (Cross-Game GTS, Wonder Trade, Link Trade Rooms, and PokeBank).
 *
 * Structured with pluggable [PfMonTransferPolicy] and [PfMonLegalityChecker] hooks so
 * in-game currency gating (Pokédollars / BP) and per-game legality rules can be attached
 * cleanly later without changing callers.
 */
object HubGameId {
    const val HGRELOADED = "hgreloaded"
    const val BOUNDLESS_BLACK2 = "boundless_black2"

    fun label(gameId: String): String = when (gameId) {
        BOUNDLESS_BLACK2 -> "BOUNDLESS B2"
        else -> "HG RELOADED"
    }

    fun shortTag(gameId: String): String = when (gameId) {
        BOUNDLESS_BLACK2 -> "BB2"
        else -> "HGRL"
    }

    fun isGen5(gameId: String): Boolean = gameId == BOUNDLESS_BLACK2
}

/** Result of evaluating a transfer or edit through [PfMonTransferPolicy]. */
data class PfTransferDecision(
    val allowed: Boolean = true,
    val costMoney: Long = 0L,
    val costBp: Int = 0,
    val warnings: List<String> = emptyList(),
    val blockReason: String? = null,
)

/** Result of evaluating a Pokémon through [PfMonLegalityChecker]. */
data class PfLegalityReport(
    val legal: Boolean = true,
    val issues: List<String> = emptyList(),
)

/** Pluggable policy gate for PokeBank / PokeLab / Cross-Game Transfers (currency + progression rules). */
interface PfMonTransferPolicy {
    fun checkTransfer(
        mon: PfMon,
        sourceGame: String,
        targetGame: String,
        playerMoney: Long = 0L,
        playerBp: Int = 0,
    ): PfTransferDecision
}

/** Pluggable legality validator for HgReloaded & Boundless Black 2 (PKHeX-style rules). */
interface PfMonLegalityChecker {
    fun validate(mon: PfMon, targetGame: String): PfLegalityReport
}

/** Default open policy (free transfers, no currency gate yet). */
object FreeOpenTransferPolicy : PfMonTransferPolicy {
    override fun checkTransfer(
        mon: PfMon,
        sourceGame: String,
        targetGame: String,
        playerMoney: Long,
        playerBp: Int,
    ): PfTransferDecision = PfTransferDecision(allowed = true)
}

/** Default permissive legality checker (placeholder until full learnset/ability rules are wired). */
object PermissiveLegalityChecker : PfMonLegalityChecker {
    override fun validate(mon: PfMon, targetGame: String): PfLegalityReport = PfLegalityReport(legal = true)
}

/** Universal National-Dex-keyed Pokémon data shared between Gen 4 (`PK4`) and Gen 5 (`PK5`). */
data class PfMon(
    val personality: Long,
    val nationalSpecies: Int,
    val heldItem: Int,
    val otId: Int,
    val secretId: Int,
    val experience: Long,
    val friendship: Int,
    val ability: Int,
    val language: Int,
    val evHp: Int,
    val evAtk: Int,
    val evDef: Int,
    val evSpd: Int,
    val evSpAtk: Int,
    val evSpDef: Int,
    val moves: IntArray,
    val pp: IntArray,
    val ppUps: IntArray,
    val ivWord: Long,
    val fatefulGenderForm: Int,
    val nature: Int,
    val nickname: String,
    val otName: String,
    val originGame: Int,
    val metLocation: Int,
    val metLevel: Int,
    val pokeball: Int,
    val otGender: Int,
    val hiddenAbility: Boolean = false,
) {
    val form: Int get() = (fatefulGenderForm ushr 3) and 0x1F
    val isEgg: Boolean get() = ((ivWord ushr 30) and 1L) != 0L
    val isNicknamed: Boolean get() = ((ivWord ushr 31) and 1L) != 0L
    val shiny: Boolean get() {
        val lo = (personality and 0xFFFFL).toInt()
        val hi = ((personality ushr 16) and 0xFFFFL).toInt()
        return (otId xor secretId xor lo xor hi) < 8
    }
}

object CrossGameMon {
    private const val BOX_MON_SIZE = 0x88

    private val BLOCK_ORDERS = arrayOf(
        "ABCD", "ABDC", "ACBD", "ACDB", "ADBC", "ADCB",
        "BACD", "BADC", "BCAD", "BCDA", "BDAC", "BDCA",
        "CABD", "CADB", "CBAD", "CBDA", "CDAB", "CDBA",
        "DABC", "DACB", "DBAC", "DBCA", "DCAB", "DCBA",
    )

    private fun rU8(b: ByteArray, o: Int): Int = b[o].toInt() and 0xFF
    private fun rU16(b: ByteArray, o: Int): Int = rU8(b, o) or (rU8(b, o + 1) shl 8)
    private fun rU32(b: ByteArray, o: Int): Long =
        rU8(b, o).toLong() or
            (rU8(b, o + 1).toLong() shl 8) or
            (rU8(b, o + 2).toLong() shl 16) or
            (rU8(b, o + 3).toLong() shl 24)

    private fun wU8(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
    }

    private fun wU16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun wU32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v and 0xFFL).toByte()
        b[o + 1] = ((v ushr 8) and 0xFFL).toByte()
        b[o + 2] = ((v ushr 16) and 0xFFL).toByte()
        b[o + 3] = ((v ushr 24) and 0xFFL).toByte()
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

    private fun checksum16(blocks: ByteArray): Int {
        var sum = 0
        for (i in 0 until 0x80 step 2) sum += rU16(blocks, i)
        return sum and 0xFFFF
    }

    private fun unshuffle(raw: ByteArray): Pair<Long, ByteArray>? {
        if (raw.size < BOX_MON_SIZE) return null
        val pid = rU32(raw, 0)
        val flags = rU16(raw, 4)
        val sum = rU16(raw, 6)
        if (pid == 0L && sum == 0) return null
        val plain = raw.copyOfRange(8, 8 + 0x80)
        val dec = if ((flags and 2) != 0) plain.takeIf { checksum16(it) == sum }
        else prngCrypt(raw, 8, 0x80, sum.toLong()).takeIf { checksum16(it) == sum }
            ?: plain.takeIf { checksum16(it) == sum }
        dec ?: return null
        val order = BLOCK_ORDERS[(((pid ushr 13) and 0x1F) % 24).toInt()]
        val unshuffled = ByteArray(0x80)
        for (bi in 0 until 4) {
            val destBlock = order[bi] - 'A'
            dec.copyInto(unshuffled, destBlock * 32, bi * 32, (bi + 1) * 32)
        }
        return pid to unshuffled
    }

    private fun shuffleAndEncrypt(pid: Long, unshuffled: ByteArray): ByteArray {
        val order = BLOCK_ORDERS[(((pid ushr 13) and 0x1F) % 24).toInt()]
        val shuffled = ByteArray(0x80)
        for (bi in 0 until 4) {
            val srcBlock = order[bi] - 'A'
            unshuffled.copyInto(shuffled, bi * 32, srcBlock * 32, (srcBlock + 1) * 32)
        }
        val sum = checksum16(shuffled)
        val enc = prngCrypt(shuffled, 0, 0x80, sum.toLong())
        val out = ByteArray(BOX_MON_SIZE)
        wU32(out, 0, pid)
        wU16(out, 4, 0)
        wU16(out, 6, sum)
        enc.copyInto(out, 8)
        return out
    }

    private fun fromGen4Char(code: Int): Char = when (code) {
        in 0x0121..0x012A -> ('0'.code + (code - 0x0121)).toChar()
        in 0x012B..0x0144 -> ('A'.code + (code - 0x012B)).toChar()
        in 0x0145..0x015E -> ('a'.code + (code - 0x0145)).toChar()
        0x01AB -> '!'
        0x01AC -> '?'
        0x01AE -> '-'
        0x01DE -> ' '
        else -> ' '
    }

    private fun decodeGen4String(buf: ByteArray, off: Int, maxChars: Int): String = buildString {
        for (i in 0 until maxChars) {
            val code = rU16(buf, off + i * 2)
            if (code == 0xFFFF || code == 0) break
            append(fromGen4Char(code))
        }
    }.trim()

    private fun encodeGen4String(s: String, buf: ByteArray, off: Int, maxChars: Int) {
        val clean = s.take(maxChars - 1)
        for (i in 0 until maxChars) {
            val code = if (i < clean.length) toGen4Char(clean[i]) else 0xFFFF
            wU16(buf, off + i * 2, code)
        }
    }

    private fun decodeGen5String(buf: ByteArray, off: Int, maxChars: Int): String = buildString {
        for (i in 0 until maxChars) {
            val ch = rU16(buf, off + i * 2)
            if (ch == 0xFFFF || ch == 0) break
            append(Gen5Text.char(ch))
        }
    }.trim()

    private fun encodeGen5String(s: String, buf: ByteArray, off: Int, maxChars: Int) {
        val clean = s.take(maxChars - 1)
        for (i in 0 until maxChars) {
            val code = if (i < clean.length) clean[i].code else 0xFFFF
            wU16(buf, off + i * 2, code)
        }
    }

    private fun toGen4Char(c: Char): Int = when (c) {
        in 'A'..'Z' -> 0x012B + (c - 'A')
        in 'a'..'z' -> 0x0145 + (c - 'a')
        in '0'..'9' -> 0x0121 + (c - '0')
        '!' -> 0x01AB
        '?' -> 0x01AC
        '.' -> 0x01AE
        '-' -> 0x01AE
        ' ' -> 0x01DE
        else -> 0x01DE
    }

    /** Decodes a 136-byte Gen 4 (`PK4`) box mon into a universal [PfMon]. */
    fun decodePk4(raw: ByteArray, sourceGame: String = HubGameId.HGRELOADED): PfMon? {
        val (pid, b) = unshuffle(raw) ?: return null
        val rawSpecies = rU16(b, 0x00)
        val natSpecies = if (sourceGame == HubGameId.HGRELOADED) HgReloaded.nationalOf(rawSpecies) else rawSpecies
        if (natSpecies <= 0) return null
        val moves = IntArray(4) { rU16(b, 0x20 + it * 2) }
        val pp = IntArray(4) { rU8(b, 0x28 + it) }
        val ppUps = IntArray(4) { rU8(b, 0x2C + it) }
        val metByte = rU8(b, 0x7C)
        val ball = rU8(b, 0x7E).takeIf { it in 1..25 } ?: rU8(b, 0x7B).takeIf { it in 1..25 } ?: 4
        return PfMon(
            personality = pid,
            nationalSpecies = natSpecies,
            heldItem = rU16(b, 0x02),
            otId = rU16(b, 0x04),
            secretId = rU16(b, 0x06),
            experience = rU32(b, 0x08),
            friendship = rU8(b, 0x0C),
            ability = rU8(b, 0x0D),
            language = rU8(b, 0x0F).takeIf { it in 1..8 } ?: 2,
            evHp = rU8(b, 0x10),
            evAtk = rU8(b, 0x11),
            evDef = rU8(b, 0x12),
            evSpd = rU8(b, 0x13),
            evSpAtk = rU8(b, 0x14),
            evSpDef = rU8(b, 0x15),
            moves = moves,
            pp = pp,
            ppUps = ppUps,
            ivWord = rU32(b, 0x30),
            fatefulGenderForm = rU8(b, 0x38),
            nature = (pid % 25L).toInt(),
            nickname = decodeGen4String(b, 0x40, 11),
            otName = decodeGen4String(b, 0x60, 8),
            originGame = rU8(b, 0x57).takeIf { it > 0 } ?: 7,
            metLocation = rU16(b, 0x78),
            metLevel = metByte and 0x7F,
            pokeball = ball,
            otGender = (metByte ushr 7) and 1,
            hiddenAbility = false,
        )
    }

    /** Decodes a 136-byte Gen 5 (`PK5`) box mon into a universal [PfMon]. */
    fun decodePk5(raw: ByteArray, sourceGame: String = HubGameId.BOUNDLESS_BLACK2): PfMon? {
        val (pid, b) = unshuffle(raw) ?: return null
        val rawSpecies = rU16(b, 0x00)
        val natSpecies = if (sourceGame == HubGameId.BOUNDLESS_BLACK2) BoundlessBlack2.nationalOf(rawSpecies) else rawSpecies
        if (natSpecies <= 0) return null
        val moves = IntArray(4) { rU16(b, 0x20 + it * 2) }
        val pp = IntArray(4) { rU8(b, 0x28 + it) }
        val ppUps = IntArray(4) { rU8(b, 0x2C + it) }
        val metByte = rU8(b, 0x7C)
        val natureByte = rU8(b, 0x39).takeIf { it in 0..24 } ?: (pid % 25L).toInt()
        return PfMon(
            personality = pid,
            nationalSpecies = natSpecies,
            heldItem = rU16(b, 0x02),
            otId = rU16(b, 0x04),
            secretId = rU16(b, 0x06),
            experience = rU32(b, 0x08),
            friendship = rU8(b, 0x0C),
            ability = rU8(b, 0x0D),
            language = rU8(b, 0x0F).takeIf { it in 1..8 } ?: 2,
            evHp = rU8(b, 0x10),
            evAtk = rU8(b, 0x11),
            evDef = rU8(b, 0x12),
            evSpd = rU8(b, 0x13),
            evSpAtk = rU8(b, 0x14),
            evSpDef = rU8(b, 0x15),
            moves = moves,
            pp = pp,
            ppUps = ppUps,
            ivWord = rU32(b, 0x30),
            fatefulGenderForm = rU8(b, 0x38),
            nature = natureByte,
            nickname = decodeGen5String(b, 0x40, 11),
            otName = decodeGen5String(b, 0x60, 8),
            originGame = rU8(b, 0x57).takeIf { it > 0 } ?: 23,
            metLocation = rU16(b, 0x78),
            metLevel = metByte and 0x7F,
            pokeball = rU8(b, 0x7B).takeIf { it in 1..25 } ?: 4,
            otGender = (metByte ushr 7) and 1,
            hiddenAbility = (rU8(b, 0x3A) and 1) != 0,
        )
    }

    /** Encodes a universal [PfMon] into a valid 136-byte Gen 4 (`PK4`) box mon. */
    fun encodePk4(mon: PfMon, targetGame: String = HubGameId.HGRELOADED): ByteArray {
        val b = ByteArray(0x80)
        val species = if (targetGame == HubGameId.HGRELOADED) HgReloaded.speciesOf(mon.nationalSpecies) else mon.nationalSpecies
        wU16(b, 0x00, species)
        wU16(b, 0x02, mon.heldItem.coerceIn(0, 0xFFFF))
        wU16(b, 0x04, mon.otId)
        wU16(b, 0x06, mon.secretId)
        wU32(b, 0x08, mon.experience)
        wU8(b, 0x0C, mon.friendship)
        wU8(b, 0x0D, mon.ability)
        wU8(b, 0x0F, mon.language)
        wU8(b, 0x10, mon.evHp)
        wU8(b, 0x11, mon.evAtk)
        wU8(b, 0x12, mon.evDef)
        wU8(b, 0x13, mon.evSpd)
        wU8(b, 0x14, mon.evSpAtk)
        wU8(b, 0x15, mon.evSpDef)
        for (i in 0 until 4) {
            wU16(b, 0x20 + i * 2, mon.moves.getOrElse(i) { 0 })
            wU8(b, 0x28 + i, mon.pp.getOrElse(i) { 10 })
            wU8(b, 0x2C + i, mon.ppUps.getOrElse(i) { 0 })
        }
        wU32(b, 0x30, mon.ivWord)
        wU8(b, 0x38, mon.fatefulGenderForm)
        encodeGen4String(mon.nickname.ifBlank { speciesName(mon.nationalSpecies) }, b, 0x40, 11)
        wU8(b, 0x57, 7) // HeartGold origin byte for clean Gen 4 display
        encodeGen4String(mon.otName.ifBlank { "Trainer" }, b, 0x60, 8)
        wU16(b, 0x78, mon.metLocation.coerceIn(0, 0xFFFF))
        wU8(b, 0x7B, mon.pokeball.coerceIn(1, 25))
        wU8(b, 0x7C, (mon.metLevel.coerceIn(1, 100)) or ((mon.otGender and 1) shl 7))
        wU8(b, 0x7E, mon.pokeball.coerceIn(1, 25))
        return shuffleAndEncrypt(mon.personality, b)
    }

    /** Encodes a universal [PfMon] into a valid 136-byte Gen 5 (`PK5`) box mon. */
    fun encodePk5(mon: PfMon, targetGame: String = HubGameId.BOUNDLESS_BLACK2): ByteArray {
        val b = ByteArray(0x80)
        val species = if (targetGame == HubGameId.BOUNDLESS_BLACK2) BoundlessBlack2.speciesOf(mon.nationalSpecies) else mon.nationalSpecies
        wU16(b, 0x00, species)
        wU16(b, 0x02, mon.heldItem.coerceIn(0, 0xFFFF))
        wU16(b, 0x04, mon.otId)
        wU16(b, 0x06, mon.secretId)
        wU32(b, 0x08, mon.experience)
        wU8(b, 0x0C, mon.friendship)
        wU8(b, 0x0D, mon.ability)
        wU8(b, 0x0F, mon.language)
        wU8(b, 0x10, mon.evHp)
        wU8(b, 0x11, mon.evAtk)
        wU8(b, 0x12, mon.evDef)
        wU8(b, 0x13, mon.evSpd)
        wU8(b, 0x14, mon.evSpAtk)
        wU8(b, 0x15, mon.evSpDef)
        for (i in 0 until 4) {
            wU16(b, 0x20 + i * 2, mon.moves.getOrElse(i) { 0 })
            wU8(b, 0x28 + i, mon.pp.getOrElse(i) { 10 })
            wU8(b, 0x2C + i, mon.ppUps.getOrElse(i) { 0 })
        }
        wU32(b, 0x30, mon.ivWord)
        wU8(b, 0x38, mon.fatefulGenderForm)
        wU8(b, 0x39, mon.nature.coerceIn(0, 24))
        wU8(b, 0x3A, if (mon.hiddenAbility) 1 else 0)
        encodeGen5String(mon.nickname.ifBlank { speciesName(mon.nationalSpecies) }, b, 0x40, 11)
        wU8(b, 0x57, 23) // Black 2 origin byte
        encodeGen5String(mon.otName.ifBlank { "Trainer" }, b, 0x60, 8)
        wU16(b, 0x78, 30001) // Poké Transfer / Cross-Game Hub met location
        wU8(b, 0x7B, mon.pokeball.coerceIn(1, 25))
        wU8(b, 0x7C, (mon.metLevel.coerceIn(1, 100)) or ((mon.otGender and 1) shl 7))
        return shuffleAndEncrypt(mon.personality, b)
    }

    /**
     * Converts a 136-byte box Pokémon from [sourceGame] into the exact format needed by [targetGame],
     * running the pluggable [policy] and [legality] hooks first.
     *
     * Same-game transfers return the original bytes untouched (fast path).
     */
    fun convertForTarget(
        raw136: ByteArray,
        sourceGame: String,
        targetGame: String,
        policy: PfMonTransferPolicy = FreeOpenTransferPolicy,
        legality: PfMonLegalityChecker = PermissiveLegalityChecker,
        playerMoney: Long = 0L,
        playerBp: Int = 0,
    ): Pair<ByteArray?, PfTransferDecision> {
        if (raw136.size < BOX_MON_SIZE) {
            return null to PfTransferDecision(allowed = false, blockReason = "Invalid Pokémon data")
        }
        val decoded = if (HubGameId.isGen5(sourceGame)) {
            decodePk5(raw136, sourceGame)
        } else {
            decodePk4(raw136, sourceGame)
        } ?: return null to PfTransferDecision(allowed = false, blockReason = "Could not decode Pokémon record")

        val legal = legality.validate(decoded, targetGame)
        if (!legal.legal) {
            return null to PfTransferDecision(
                allowed = false,
                blockReason = legal.issues.firstOrNull() ?: "Failed legality check",
            )
        }
        val decision = policy.checkTransfer(decoded, sourceGame, targetGame, playerMoney, playerBp)
        if (!decision.allowed) return null to decision

        // Fast path: same game format
        if (sourceGame == targetGame) {
            return raw136.copyOf(BOX_MON_SIZE) to decision
        }

        val converted = if (HubGameId.isGen5(targetGame)) {
            encodePk5(decoded, targetGame)
        } else {
            encodePk4(decoded, targetGame)
        }
        return converted to decision
    }
}
