package com.pokedaisy.app.companion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pokedaisy.app.companion.data.Gen4Text
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.hasData
import com.pokedaisy.app.companion.data.isDsGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.time.TimeSource

enum class OnlineBattlePhase {
    IDLE,
    READING_PARTY,
    WAITING_OPPONENT_PARTY,
    LAUNCHING,
    IN_BATTLE,
    WAITING_TURN,
    FINISHED,
    ERROR,
}

data class OnlineBattleUiState(
    val phase: OnlineBattlePhase = OnlineBattlePhase.IDLE,
    val challengeId: Int = 0,
    val playerId: String = "",
    val trainerName: String = "",
    val opponentId: String = "",
    val opponentName: String = "",
    val oppGender: Int = 0,
    val format: String = "SINGLES",
    val levelRule: String = "LV50",
    val turnNumber: Int = 0,
    val subTurn: Int = 0,
    val statusText: String = "",
    val finishedResult: String = "", // WIN / LOSE / DRAW
)

private suspend fun ItemUse.readOnlinePartySuspend(): List<ByteArray> =
    suspendCancellableCoroutine { cont -> readOnlineParty { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.readOnlineRamSuspend(addr: Long, len: Int): ByteArray? =
    suspendCancellableCoroutine { cont -> readOnlineRam(addr, len) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.writeOnlineRamSuspend(addr: Long, bytes: ByteArray): Boolean =
    suspendCancellableCoroutine { cont -> writeOnlineRam(addr, bytes) { if (cont.isActive) cont.resume(it) } }

/**
 * Lockstep Wi-Fi battle coordinator driving the HeartGold Reloaded fixed Main RAM
 * mailbox (`PFB_MAILBOX_ADDR = 0x023C7300` and `PFB_OPP_PARTY_ADDR = 0x023D0000`,
 * matching `include/pfb_battle.h`).
 * Works across all PokeFlower DS cores (DSperate, BananaDS, melonDS).
 */
object OnlineBattleBridge {
    private const val PFB_MAILBOX_ADDR = 0x023C7300L
    private const val PFB_OPP_PARTY_ADDR = 0x023D0000L
    private const val PFB_MAGIC = 0x50464231L
    private const val PFB_VERSION = 1

    private const val PFB_STATE_IDLE = 0
    private const val PFB_STATE_LAUNCH_REQ = 1
    private const val PFB_STATE_IN_BATTLE = 2
    private const val PFB_STATE_WAIT_ACTION = 3
    private const val PFB_STATE_ACTION_READY = 4
    private const val PFB_STATE_ENDED = 5
    private const val PFB_STATE_FORFEIT_WIN = 6
    private const val PFB_STATE_FORFEIT_LOSE = 7

    private const val PFB_RESULT_WIN = 1
    private const val PFB_RESULT_LOSE = 2
    private const val PFB_RESULT_DRAW = 3

    private const val PFB_MAILBOX_SIZE = 0x38
    private const val PFB_OPP_PARTY_SIZE = 6 * 236
    private const val OPPONENT_TURN_TIMEOUT_MS = 90_000L

    var state by mutableStateOf(OnlineBattleUiState())
        private set

    private var activeSession: HubBattleSession? = null
    private var mailboxWrittenForChallenge = 0
    private var lastSubmittedTurnKey = ""
    private var turnWaitKey = ""
    private var turnWaitMark = TimeSource.Monotonic.markNow()
    private var lastHubPollMark = TimeSource.Monotonic.markNow()
    private var finishReportedChallenge = 0

    suspend fun startMatch(
        challenge: HubBattleChallenge,
        playerId: String,
        trainerName: String,
        oppGender: Int,
        itemUse: ItemUse,
    ) {
        if (!itemUse.canOnlineBattle()) {
            state = OnlineBattleUiState(
                phase = OnlineBattlePhase.ERROR,
                challengeId = challenge.id,
                statusText = "Requires HeartGold / SoulSilver running.",
            )
            return
        }

        val oppId = if (challenge.fromId == playerId) challenge.toId else challenge.fromId
        val oppName = if (challenge.fromId == playerId) challenge.toName else challenge.fromName
        activeSession = null
        mailboxWrittenForChallenge = 0
        lastSubmittedTurnKey = ""
        turnWaitKey = ""
        finishReportedChallenge = 0

        state = OnlineBattleUiState(
            phase = OnlineBattlePhase.READING_PARTY,
            challengeId = challenge.id,
            playerId = playerId,
            trainerName = trainerName,
            opponentId = oppId,
            opponentName = oppName,
            oppGender = oppGender.coerceIn(0, 1),
            format = challenge.format,
            levelRule = challenge.levelRule,
            statusText = "Reading your party...",
        )

        val party = itemUse.readOnlinePartySuspend()
        if (party.isEmpty()) {
            state = state.copy(
                phase = OnlineBattlePhase.ERROR,
                statusText = "Could not read your party from RAM. Load your save first.",
            )
            return
        }

        val session = withContext(Dispatchers.IO) {
            runCatching {
                OnlineHubClient.battleSessionReady(challenge.id, playerId, trainerName, party)
            }.getOrNull()
        }

        if (session == null) {
            state = state.copy(
                phase = OnlineBattlePhase.ERROR,
                statusText = "Could not join battle session on server.",
            )
            return
        }

        activeSession = session
        if (session.status == "ACTIVE" && session.oppPartyPk4.isNotEmpty()) {
            launchMailbox(session, itemUse)
        } else {
            lastHubPollMark = TimeSource.Monotonic.markNow()
            state = state.copy(
                phase = OnlineBattlePhase.WAITING_OPPONENT_PARTY,
                statusText = "Waiting for $oppName to enter battle...",
            )
        }
    }

    suspend fun tick(itemUse: ItemUse) {
        val cur = state
        when (cur.phase) {
            OnlineBattlePhase.IDLE,
            OnlineBattlePhase.READING_PARTY,
            OnlineBattlePhase.FINISHED,
            OnlineBattlePhase.ERROR -> return

            OnlineBattlePhase.WAITING_OPPONENT_PARTY -> {
                val polled = withContext(Dispatchers.IO) {
                    runCatching { OnlineHubClient.battleSessionPoll(cur.challengeId, cur.playerId) }.getOrNull()
                }
                if (polled != null) {
                    activeSession = polled
                    when {
                        polled.status == "CANCELLED" -> {
                            clearMailbox(itemUse)
                            state = cur.copy(
                                phase = OnlineBattlePhase.ERROR,
                                statusText = "${cur.opponentName} cancelled the battle.",
                            )
                        }
                        polled.status == "ACTIVE" && polled.oppPartyPk4.isNotEmpty() -> {
                            launchMailbox(polled, itemUse)
                        }
                    }
                }
            }

            OnlineBattlePhase.LAUNCHING,
            OnlineBattlePhase.IN_BATTLE,
            OnlineBattlePhase.WAITING_TURN -> {
                val hdr = itemUse.readOnlineRamSuspend(PFB_MAILBOX_ADDR, 0x28) ?: return
                if (hdr.size < 0x28 || readU32Le(hdr, 0x00) != PFB_MAGIC) {
                    // If the game was reset mid-battle, mailbox magic is cleared; close the hub session cleanly.
                    if (cur.phase == OnlineBattlePhase.IN_BATTLE || cur.phase == OnlineBattlePhase.WAITING_TURN) {
                        if (finishReportedChallenge != cur.challengeId) {
                            finishReportedChallenge = cur.challengeId
                            withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.battleSessionCancel(cur.challengeId, cur.playerId) }
                            }
                        }
                        state = OnlineBattleUiState()
                        activeSession = null
                        mailboxWrittenForChallenge = 0
                        lastSubmittedTurnKey = ""
                        turnWaitKey = ""
                    }
                    return
                }
                val mbState = hdr[0x05].toInt() and 0xFF
                val turnNumber = readU16Le(hdr, 0x14)
                val subTurn = hdr[0x16].toInt() and 0xFF
                val mbResult = hdr[0x0B].toInt() and 0xFF

                when (mbState) {
                    PFB_STATE_LAUNCH_REQ -> {
                        if (cur.phase != OnlineBattlePhase.LAUNCHING || cur.statusText.isBlank()) {
                            state = cur.copy(
                                phase = OnlineBattlePhase.LAUNCHING,
                                statusText = "Return to overworld to start battle vs ${cur.opponentName}...",
                            )
                        }
                        pollCancellationIfDue(cur, itemUse, writeForfeitOnCancel = false)
                    }

                    PFB_STATE_IN_BATTLE -> {
                        lastSubmittedTurnKey = ""
                        turnWaitKey = ""
                        if (cur.phase != OnlineBattlePhase.IN_BATTLE || cur.turnNumber != turnNumber) {
                            state = cur.copy(
                                phase = OnlineBattlePhase.IN_BATTLE,
                                turnNumber = turnNumber,
                                subTurn = subTurn,
                                statusText = if (turnNumber == 0) {
                                    "Battle vs ${cur.opponentName} starting!"
                                } else {
                                    "Turn $turnNumber vs ${cur.opponentName}"
                                },
                            )
                        }
                        pollCancellationIfDue(cur, itemUse, writeForfeitOnCancel = true)
                    }

                    PFB_STATE_WAIT_ACTION -> {
                        val turnKey = "$turnNumber:$subTurn"
                        val localHex = toHex(hdr, 0x18, 8)
                        if (turnWaitKey != turnKey) {
                            turnWaitKey = turnKey
                            turnWaitMark = TimeSource.Monotonic.markNow()
                        }
                        if (cur.phase != OnlineBattlePhase.WAITING_TURN || cur.turnNumber != turnNumber || cur.subTurn != subTurn) {
                            state = cur.copy(
                                phase = OnlineBattlePhase.WAITING_TURN,
                                turnNumber = turnNumber,
                                subTurn = subTurn,
                                statusText = "Turn $turnNumber: Waiting for ${cur.opponentName}...",
                            )
                        }
                        if (lastSubmittedTurnKey != turnKey) {
                            val res = withContext(Dispatchers.IO) {
                                runCatching {
                                    OnlineHubClient.battleSessionAction(
                                        challengeId = cur.challengeId,
                                        playerId = cur.playerId,
                                        turn = turnNumber,
                                        subTurn = subTurn,
                                        actionHex = localHex,
                                    )
                                }.getOrNull()
                            }
                            if (res != null && res.ok) {
                                lastSubmittedTurnKey = turnKey
                                if (res.status == "CANCELLED") {
                                    itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_FORFEIT_WIN.toByte()))
                                    return
                                }
                                if (res.bothReady && res.remoteActionHex.length == 16) {
                                    applyRemoteTurnToMailbox(itemUse, res.turnSeed, res.remoteActionHex)
                                    return
                                }
                            }
                        } else {
                            if (turnWaitMark.elapsedNow().inWholeMilliseconds >= OPPONENT_TURN_TIMEOUT_MS) {
                                withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.battleSessionCancel(cur.challengeId, cur.playerId) }
                                }
                                itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_FORFEIT_WIN.toByte()))
                                state = cur.copy(statusText = "Opponent timed out — awarding win...")
                                return
                            }
                            val polled = withContext(Dispatchers.IO) {
                                runCatching {
                                    OnlineHubClient.battleSessionPoll(cur.challengeId, cur.playerId, turnNumber, subTurn)
                                }.getOrNull()
                            }
                            if (polled != null) {
                                if (polled.status == "CANCELLED") {
                                    itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_FORFEIT_WIN.toByte()))
                                    return
                                }
                                if (polled.turnReady && polled.remoteActionHex.length == 16) {
                                    applyRemoteTurnToMailbox(itemUse, polled.turnSeed, polled.remoteActionHex)
                                    return
                                }
                            }
                        }
                    }

                    PFB_STATE_ENDED -> {
                        val resultStr = when (mbResult) {
                            PFB_RESULT_WIN -> "WIN"
                            PFB_RESULT_LOSE -> "LOSE"
                            else -> "DRAW"
                        }
                        if (finishReportedChallenge != cur.challengeId) {
                            finishReportedChallenge = cur.challengeId
                            val sess = activeSession
                            val oppId = sess?.let { if (it.isHost) it.guestId else it.hostId } ?: cur.opponentId
                            if (mbResult == PFB_RESULT_WIN || mbResult == PFB_RESULT_LOSE) {
                                val winnerId = if (mbResult == PFB_RESULT_WIN) cur.playerId else oppId
                                withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.battleSessionFinish(cur.challengeId, cur.playerId, winnerId) }
                                }
                            } else {
                                withContext(Dispatchers.IO) {
                                    runCatching { OnlineHubClient.battleSessionCancel(cur.challengeId, cur.playerId) }
                                }
                            }
                            clearMailbox(itemUse)
                        }
                        state = cur.copy(
                            phase = OnlineBattlePhase.FINISHED,
                            finishedResult = resultStr,
                            statusText = when (resultStr) {
                                "WIN" -> "VICTORY vs ${cur.opponentName}!"
                                "LOSE" -> "DEFEAT vs ${cur.opponentName}."
                                else -> "DRAW vs ${cur.opponentName}."
                            },
                        )
                    }
                }
            }
        }
    }

    suspend fun forfeit(itemUse: ItemUse?) {
        val cur = state
        if (cur.challengeId > 0 && cur.playerId.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                runCatching { OnlineHubClient.battleSessionCancel(cur.challengeId, cur.playerId) }
            }
        }
        if (itemUse != null) {
            val hdr = itemUse.readOnlineRamSuspend(PFB_MAILBOX_ADDR, 8)
            val mbState = if (hdr != null && hdr.size >= 8 && readU32Le(hdr, 0) == PFB_MAGIC) {
                hdr[5].toInt() and 0xFF
            } else {
                PFB_STATE_IDLE
            }
            if (mbState >= PFB_STATE_IN_BATTLE && mbState < PFB_STATE_ENDED) {
                itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_FORFEIT_LOSE.toByte()))
            } else {
                clearMailbox(itemUse)
            }
        }
        state = OnlineBattleUiState()
        activeSession = null
        mailboxWrittenForChallenge = 0
        lastSubmittedTurnKey = ""
        turnWaitKey = ""
    }

    fun dismiss() {
        state = OnlineBattleUiState()
        activeSession = null
        mailboxWrittenForChallenge = 0
        lastSubmittedTurnKey = ""
        turnWaitKey = ""
    }

    private suspend fun pollCancellationIfDue(
        cur: OnlineBattleUiState,
        itemUse: ItemUse,
        writeForfeitOnCancel: Boolean,
    ) {
        if (lastHubPollMark.elapsedNow().inWholeMilliseconds < 3_500L) return
        lastHubPollMark = TimeSource.Monotonic.markNow()
        val polled = withContext(Dispatchers.IO) {
            runCatching { OnlineHubClient.battleSessionPoll(cur.challengeId, cur.playerId) }.getOrNull()
        } ?: return
        if (polled.status == "CANCELLED") {
            if (writeForfeitOnCancel) {
                itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_FORFEIT_WIN.toByte()))
            } else {
                clearMailbox(itemUse)
                state = cur.copy(
                    phase = OnlineBattlePhase.ERROR,
                    statusText = "${cur.opponentName} cancelled the battle.",
                )
            }
        }
    }

    private suspend fun launchMailbox(session: HubBattleSession, itemUse: ItemUse) {
        if (mailboxWrittenForChallenge == session.challengeId) return
        mailboxWrittenForChallenge = session.challengeId

        val cur = state
        val payload = ByteArray(PFB_MAILBOX_SIZE)
        val oppParty = ByteArray(PFB_OPP_PARTY_SIZE)
        val oppCount = session.oppPartyPk4.size.coerceIn(1, 6)
        payload[0x08] = if (session.levelRule.equals("OPEN", ignoreCase = true)) 1 else 0
        payload[0x09] = oppCount.toByte()
        payload[0x0A] = cur.oppGender.coerceIn(0, 1).toByte()
        payload[0x0B] = 0 // result = NONE
        writeU32Le(payload, 0x0C, session.baseSeed)
        encodeGen4Name(session.opponentName).copyInto(payload, 0x28)
        for (i in 0 until oppCount) {
            val mon = session.oppPartyPk4[i]
            if (mon.size == 236) {
                mon.copyInto(oppParty, i * 236)
            }
        }

        // Write opponent party + mailbox body (+0x08..+0x37) BEFORE header (+0x00..+0x07) so ROM never sees partial data.
        val okParty = itemUse.writeOnlineRamSuspend(PFB_OPP_PARTY_ADDR, oppParty)
        val bodyBytes = payload.copyOfRange(0x08, PFB_MAILBOX_SIZE)
        val okBody = if (okParty) itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x08, bodyBytes) else false

        val header = ByteArray(8)
        writeU32Le(header, 0x00, PFB_MAGIC)
        header[0x04] = PFB_VERSION.toByte()
        header[0x05] = PFB_STATE_LAUNCH_REQ.toByte()
        header[0x06] = if (session.isHost) 1 else 0
        header[0x07] = if (session.format.equals("DOUBLES", ignoreCase = true)) 1 else 0
        val okHdr = if (okParty && okBody) itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR, header) else false

        if (okHdr) {
            lastHubPollMark = TimeSource.Monotonic.markNow()
            state = cur.copy(
                phase = OnlineBattlePhase.LAUNCHING,
                statusText = "Teams synced! Return to overworld to start battle...",
            )
        } else {
            mailboxWrittenForChallenge = 0
            state = cur.copy(
                phase = OnlineBattlePhase.ERROR,
                statusText = "Failed to write battle mailbox to DS RAM.",
            )
        }
    }

    private suspend fun applyRemoteTurnToMailbox(
        itemUse: ItemUse,
        turnSeed: Long,
        remoteActionHex: String,
    ) {
        val seedBytes = ByteArray(4)
        writeU32Le(seedBytes, 0, turnSeed)
        val remoteBytes = fromHex(remoteActionHex) ?: return
        itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x10, seedBytes)
        itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x20, remoteBytes)
        itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR + 0x05, byteArrayOf(PFB_STATE_ACTION_READY.toByte()))
        state = state.copy(
            phase = OnlineBattlePhase.IN_BATTLE,
            statusText = "Executing Turn ${state.turnNumber}...",
        )
    }

    private suspend fun clearMailbox(itemUse: ItemUse) {
        itemUse.writeOnlineRamSuspend(PFB_MAILBOX_ADDR, ByteArray(16))
    }

    private fun encodeGen4Name(name: String): ByteArray {
        val out = ByteArray(16) { 0xFF.toByte() }
        val clean = name.trim().take(7)
        for (i in clean.indices) {
            val code = Gen4Text.encode(clean[i].toString())?.firstOrNull() ?: 0x01DE
            out[i * 2] = (code and 0xFF).toByte()
            out[i * 2 + 1] = ((code ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun readU16Le(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun readU32Le(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFFL) or
            ((b[o + 1].toLong() and 0xFFL) shl 8) or
            ((b[o + 2].toLong() and 0xFFL) shl 16) or
            ((b[o + 3].toLong() and 0xFFL) shl 24)

    private fun writeU32Le(b: ByteArray, o: Int, v: Long) {
        b[o] = (v and 0xFFL).toByte()
        b[o + 1] = ((v ushr 8) and 0xFFL).toByte()
        b[o + 2] = ((v ushr 16) and 0xFFL).toByte()
        b[o + 3] = ((v ushr 24) and 0xFFL).toByte()
    }

    private fun toHex(b: ByteArray, off: Int, len: Int): String {
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(len * 2)
        for (i in off until off + len) {
            val v = b[i].toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    private fun fromHex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = s[i * 2].digitToIntOrNull(16) ?: return null
            val lo = s[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

/**
 * Companion-root coroutine driver for [OnlineBattleBridge] so active battles
 * keep syncing turn actions seamlessly when the Companion overlay is closed.
 */
@Composable
fun OnlineBattleBridgeEffect(snapshot: SnapshotView, itemUse: ItemUse?) {
    val active = snapshot.hasData && snapshot.game.isDsGame && itemUse != null && itemUse.canOnlineBattle()
    val phase = OnlineBattleBridge.state.phase
    val running = phase != OnlineBattlePhase.IDLE &&
        phase != OnlineBattlePhase.FINISHED &&
        phase != OnlineBattlePhase.ERROR
    LaunchedEffect(active, running) {
        if (!active || !running || itemUse == null) return@LaunchedEffect
        while (OnlineBattleBridge.state.phase != OnlineBattlePhase.IDLE &&
            OnlineBattleBridge.state.phase != OnlineBattlePhase.FINISHED &&
            OnlineBattleBridge.state.phase != OnlineBattlePhase.ERROR
        ) {
            runCatching { OnlineBattleBridge.tick(itemUse) }
            val delayMs = when (OnlineBattleBridge.state.phase) {
                OnlineBattlePhase.WAITING_OPPONENT_PARTY -> 1_100L
                OnlineBattlePhase.WAITING_TURN -> 350L
                else -> 220L
            }
            delay(delayMs)
        }
    }
}
