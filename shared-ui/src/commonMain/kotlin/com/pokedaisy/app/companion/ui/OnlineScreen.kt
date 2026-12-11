package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing
import com.pokedaisy.app.companion.HGSS_BADGE_DEFS
import com.pokedaisy.app.companion.HubBattleChallenge
import com.pokedaisy.app.companion.HubChatMessage
import com.pokedaisy.app.companion.HubGtsListing
import com.pokedaisy.app.companion.HubHealth
import com.pokedaisy.app.companion.HubInboxItem
import com.pokedaisy.app.companion.HubLobbyState
import com.pokedaisy.app.companion.HubMonSummary
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.HubPlayerProfile
import com.pokedaisy.app.companion.HubTradeRoom
import com.pokedaisy.app.companion.ItemUse
import com.pokedaisy.app.companion.OnlineBattleBridge
import com.pokedaisy.app.companion.OnlineBattlePhase
import com.pokedaisy.app.companion.OnlineHubClient
import com.pokedaisy.app.companion.badgeDefsForGame
import com.pokedaisy.app.companion.data.CrossGameMon
import com.pokedaisy.app.companion.data.Gen4PcSlot
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.hasData
import com.pokedaisy.app.companion.data.isDsGame
import com.pokedaisy.app.companion.data.speciesName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

private enum class OnlineSubTab(val label: String) {
    LOBBY("LOBBY"),
    GTS("GTS"),
    TRADE("TRADE"),
    BOARD("BOARD"),
}

private val STATUS_OPTIONS = listOf("ONLINE", "LFB", "LFT")
private val LEADERBOARD_SORTS = listOf("badges" to "BADGE", "wins" to "WINS", "dex" to "DEX", "playtime" to "TIME", "trades" to "TRD")
private val QUICK_CHATS = listOf("LF Battle!", "LF Trade!", "GG!", "Check GTS!")

/**
 * Background telemetry heartbeat & automatic Gym Clear Team recorder.
 * Lives at the CompanionScreen level so beating a Gym Leader captures the
 * winning party even when the player is on PARTY / BATTLE / MAP.
 */
@Composable
fun OnlineHeartbeatEffect(snapshot: SnapshotView) {
    val active = snapshot.hasData &&
        snapshot.game.isDsGame &&
        snapshot.party.isNotEmpty() &&
        !snapshot.trainerName.isNullOrBlank() &&
        snapshot.trainerId != 0
    val playerId = if (active) OnlineHubClient.playerIdFor(snapshot) else ""
    var lastBadges by remember(snapshot.game, playerId) { mutableIntStateOf(-1) }
    var lastSyncTick by remember(snapshot.game, playerId) { mutableIntStateOf(0) }

    val currentBadges = if (active) OnlineHubClient.badgesMaskFor(snapshot) else -1

    // Detect a single newly earned badge bit (0 -> 1) after the save's initial badges have loaded.
    // Ignoring multi-badge jumps prevents title-screen / save-load transitions from stamping all
    // previously earned badges with the player's current higher-level party.
    LaunchedEffect(active, playerId, currentBadges) {
        if (!active || playerId.isEmpty() || currentBadges < 0) return@LaunchedEffect
        val prev = lastBadges
        lastBadges = currentBadges
        if (prev >= 0) {
            val newlyEarned = (0 until 16).filter { bit ->
                ((prev shr bit) and 1) == 0 && ((currentBadges shr bit) and 1) == 1
            }
            if (newlyEarned.size == 1) {
                val team = OnlineHubClient.partySummaries(snapshot.party)
                withContext(Dispatchers.IO) {
                    runCatching {
                        OnlineHubClient.heartbeat(
                            snapshot = snapshot,
                            newGymClears = newlyEarned.map { it to team },
                        )
                    }
                }
            }
        }
    }

    // Periodic lightweight heartbeat every 25s while playing
    LaunchedEffect(active, playerId) {
        if (!active || playerId.isEmpty()) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                runCatching { OnlineHubClient.heartbeat(snapshot) }
            }
            lastSyncTick++
            delay(25_000)
        }
    }
}

private sealed class PcPickPurpose {
    data object GtsDeposit : PcPickPurpose()
    data object WonderTrade : PcPickPurpose()
    data class GtsTrade(val listing: HubGtsListing) : PcPickPurpose()
    data class RoomOffer(val code: String) : PcPickPurpose()
}

private suspend fun ItemUse.readOnlinePcSuspend(): List<Gen4PcSlot> =
    suspendCancellableCoroutine { cont -> readOnlinePc { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.takeOnlinePcSuspend(box: Int, slot: Int, personality: Long): ByteArray? =
    suspendCancellableCoroutine { cont -> takeOnlinePc(box, slot, personality) { if (cont.isActive) cont.resume(it) } }

private suspend fun ItemUse.placeOnlinePcSuspend(pk4: ByteArray, preferBox: Int = -1, preferSlot: Int = -1): Pair<Int, Int>? =
    suspendCancellableCoroutine { cont -> placeOnlinePc(pk4, preferBox, preferSlot) { if (cont.isActive) cont.resume(it) } }

/**
 * The unified ONLINE tab: Lobby + Chat + Option-A Battle Matchmaking,
 * Interactive GTS + Wonder Trade + Inbox, Link Trade Rooms, and Leaderboard with Badge
 * Status & Teams Used to Win Gyms — all styled with PokeFlower's OPTION UI.
 */
@Composable
fun OnlineScreen(
    snapshot: SnapshotView,
    modifier: Modifier = Modifier,
    itemUse: ItemUse? = null,
) {
    val m = rememberGbaTextMetrics()
    val small = rememberGbaTextMetrics(1f)
    val scope = rememberCoroutineScope()
    val playerId = remember(snapshot.game, snapshot.trainerId, snapshot.trainerName) { OnlineHubClient.playerIdFor(snapshot) }
    val myGameId = remember(snapshot.game) { OnlineHubClient.gameIdFor(snapshot) }
    val trainerName = remember(snapshot.trainerName) { OnlineHubClient.trainerNameFor(snapshot) }

    var subTab by remember { mutableStateOf(OnlineSubTab.LOBBY) }
    var myStatus by remember { mutableStateOf("ONLINE") }
    var health by remember { mutableStateOf<HubHealth?>(null) }
    var lobby by remember { mutableStateOf<HubLobbyState?>(null) }
    var boardSort by remember { mutableStateOf("badges") }
    var boardGame by remember(myGameId) { mutableStateOf(myGameId) }
    var leaderboard by remember { mutableStateOf<List<HubPlayer>>(emptyList()) }
    var openProfile by remember { mutableStateOf<HubPlayerProfile?>(null) }
    var editingCardPlayer by remember { mutableStateOf<HubPlayer?>(null) }
    var savingCard by remember { mutableStateOf(false) }
    var gtsListings by remember { mutableStateOf<List<HubGtsListing>>(emptyList()) }
    var gtsShinyOnly by remember { mutableStateOf(false) }
    var inboxItems by remember { mutableStateOf<List<HubInboxItem>>(emptyList()) }
    var showInbox by remember { mutableStateOf(false) }
    var activeRoom by remember { mutableStateOf<HubTradeRoom?>(null) }
    var roomCodeInput by remember { mutableStateOf("") }
    var myRoomOfferSlot by remember { mutableStateOf<Gen4PcSlot?>(null) }
    var swappedRoomCodes by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pcPickPurpose by remember { mutableStateOf<PcPickPurpose?>(null) }
    var pcSlots by remember { mutableStateOf<List<Gen4PcSlot>>(emptyList()) }
    var pcLoading by remember { mutableStateOf(false) }
    var battleFormat by remember { mutableStateOf("SINGLES") }
    var battleLevelRule by remember { mutableStateOf("LV50") }
    var chatInput by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    var offlineError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun showNotice(msg: String) {
        notice = msg
    }

    fun refreshAll() {
        scope.launch {
            loading = true
            offlineError = null
            try {
                withContext(Dispatchers.IO) {
                    if (snapshot.hasData) {
                        OnlineHubClient.heartbeat(snapshot, status = myStatus)
                    }
                    val h = OnlineHubClient.health()
                    health = h
                    when (subTab) {
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.GTS -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                        }
                        OnlineSubTab.TRADE -> {
                            activeRoom?.let { r ->
                                activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                            }
                        }
                        OnlineSubTab.BOARD -> leaderboard = OnlineHubClient.fetchLeaderboard(boardSort, boardGame)
                    }
                }
            } catch (e: Exception) {
                offlineError = e.message ?: "Can't reach Online Hub server"
            } finally {
                loading = false
            }
        }
    }

    fun openPcPicker(purpose: PcPickPurpose) {
        val use = itemUse
        if (use == null || !use.canOnlinePc()) {
            showNotice("PC Box sync requires HeartGold Reloaded or Boundless Black 2 running.")
            return
        }
        if (snapshot.inBattle) {
            showNotice("Finish your battle before moving PC Box Pokémon.")
            return
        }
        pcPickPurpose = purpose
        pcLoading = true
        scope.launch {
            pcSlots = use.readOnlinePcSuspend().filter { !it.isEgg }
            pcLoading = false
        }
    }

    fun handlePcSlotPicked(chosen: Gen4PcSlot) {
        val purpose = pcPickPurpose ?: return
        val use = itemUse ?: return
        pcPickPurpose = null
        scope.launch {
            when (purpose) {
                is PcPickPurpose.GtsDeposit -> {
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box (slot changed).")
                        return@launch
                    }
                    val ok = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.gtsDeposit(playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrDefault(false)
                    }
                    if (ok) {
                        showNotice("Deposited ${chosen.nickname.ifBlank { speciesName(chosen.species) }} to GTS! Save in-game to keep changes.")
                        refreshAll()
                    } else {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice("GTS deposit failed — Pokémon safely returned to Box ${chosen.box + 1}.")
                    }
                }
                is PcPickPurpose.WonderTrade -> {
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box.")
                        return@launch
                    }
                    val res = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.wonderSubmit(playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (res == null || !res.ok) {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice("Wonder Trade failed — Pokémon returned to Box ${chosen.box + 1}.")
                    } else if (res.matched && res.receivedPk4 != null) {
                        val (converted, decision) = CrossGameMon.convertForTarget(res.receivedPk4, res.sourceGame, myGameId)
                        if (converted == null) {
                            showNotice(decision.blockReason ?: "Could not convert received Pokémon for this game.")
                        } else {
                            val placed = use.placeOnlinePcSuspend(converted, chosen.box, chosen.slot)
                            val crossTag = if (res.sourceGame != myGameId) " [${HubGameId.shortTag(res.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                            if (placed != null) {
                                showNotice("Wonder Trade matched$crossTag! Received ${speciesName(res.species)} Lv.${res.level} from ${res.fromName} in Box ${placed.first + 1}!")
                            } else {
                                showNotice("Wonder Trade matched, but all PC Boxes are full!")
                            }
                        }
                        refreshAll()
                    } else {
                        showNotice("Sent to Wonder Trade pool! When matched, claim your new Pokémon in GTS -> INBOX.")
                        refreshAll()
                    }
                }
                is PcPickPurpose.GtsTrade -> {
                    val listing = purpose.listing
                    if (listing.wantSpecies > 0 && chosen.species != listing.wantSpecies) {
                        showNotice("This listing wants ${speciesName(listing.wantSpecies)}.")
                        return@launch
                    }
                    val pk4 = use.takeOnlinePcSuspend(chosen.box, chosen.slot, chosen.personality)
                    if (pk4 == null) {
                        showNotice("Could not remove Pokémon from PC Box.")
                        return@launch
                    }
                    val res = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.gtsTrade(listing.id, playerId, trainerName, chosen, pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (res == null || !res.ok || res.receivedPk4 == null) {
                        use.placeOnlinePcSuspend(pk4, chosen.box, chosen.slot)
                        showNotice(res?.error ?: "GTS trade failed — Pokémon returned to Box ${chosen.box + 1}.")
                    } else {
                        val (converted, decision) = CrossGameMon.convertForTarget(res.receivedPk4, res.sourceGame, myGameId)
                        if (converted == null) {
                            showNotice(decision.blockReason ?: "Could not convert received Pokémon for this game.")
                        } else {
                            val placed = use.placeOnlinePcSuspend(converted, chosen.box, chosen.slot)
                            val crossTag = if (res.sourceGame != myGameId) " [${HubGameId.shortTag(res.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                            showNotice(
                                if (placed != null) "Traded$crossTag! Received ${speciesName(res.species)} from ${res.fromName} in Box ${placed.first + 1}! Save in-game."
                                else "Trade succeeded, but PC Boxes are full!"
                            )
                        }
                        refreshAll()
                    }
                }
                is PcPickPurpose.RoomOffer -> {
                    myRoomOfferSlot = chosen
                    val updated = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.tradeOffer(purpose.code, playerId, chosen, chosen.pk4, sourceGame = myGameId) }.getOrNull()
                    }
                    if (updated != null) {
                        activeRoom = updated
                        showNotice("Offered ${chosen.nickname.ifBlank { speciesName(chosen.species) }}! Hit CONFIRM when ready.")
                    } else {
                        showNotice("Could not post trade offer.")
                    }
                }
            }
        }
    }

    LaunchedEffect(subTab, boardSort, boardGame, gtsShinyOnly, myStatus) {
        refreshAll()
    }

    // Auto-refresh active sub-tab every 12 seconds while viewing ONLINE
    LaunchedEffect(subTab, activeRoom?.code, boardGame) {
        while (true) {
            delay(12_000)
            withContext(Dispatchers.IO) {
                runCatching {
                    health = OnlineHubClient.health()
                    when (subTab) {
                        OnlineSubTab.LOBBY -> lobby = OnlineHubClient.fetchLobby(playerId)
                        OnlineSubTab.BOARD -> leaderboard = OnlineHubClient.fetchLeaderboard(boardSort, boardGame)
                        OnlineSubTab.GTS -> {
                            gtsListings = OnlineHubClient.fetchGts(shinyOnly = gtsShinyOnly)
                            inboxItems = OnlineHubClient.fetchInbox(playerId)
                        }
                        OnlineSubTab.TRADE -> activeRoom?.let { r ->
                            activeRoom = OnlineHubClient.tradeState(r.code, playerId) ?: r
                        }
                    }
                }
            }
        }
    }

    // Auto-complete Link Trade Room swap in live PC Box RAM once both trainers confirm
    LaunchedEffect(activeRoom?.code, activeRoom?.status, activeRoom?.receivedPk4B64) {
        val room = activeRoom ?: return@LaunchedEffect
        val use = itemUse ?: return@LaunchedEffect
        if (room.status == "COMPLETED" && room.code !in swappedRoomCodes && !room.receivedPk4B64.isNullOrBlank()) {
            val receivedRaw = OnlineHubClient.decodePk4(room.receivedPk4B64) ?: return@LaunchedEffect
            val srcGame = room.receivedSourceGame ?: HubGameId.HGRELOADED
            val (converted, decision) = CrossGameMon.convertForTarget(receivedRaw, srcGame, myGameId)
            val offered = myRoomOfferSlot
            swappedRoomCodes = swappedRoomCodes + room.code
            if (converted == null) {
                showNotice(decision.blockReason ?: "Could not convert trade partner's Pokémon.")
                return@LaunchedEffect
            }
            if (offered != null) {
                use.takeOnlinePcSuspend(offered.box, offered.slot, offered.personality)
            }
            val placed = use.placeOnlinePcSuspend(converted, offered?.box ?: -1, offered?.slot ?: -1)
            myRoomOfferSlot = null
            val crossTag = if (srcGame != myGameId) " [${HubGameId.shortTag(srcGame)}→${HubGameId.shortTag(myGameId)}]" else ""
            showNotice(
                if (placed != null) "Link Trade$crossTag complete! Received Pokémon placed in Box ${placed.first + 1}. Save in-game!"
                else "Link Trade complete, but PC Boxes are full!"
            )
        }
    }

    // Back closes card editor, PC picker, or open trainer profile before leaving the tab
    CompanionBackHandler(enabled = editingCardPlayer != null || pcPickPurpose != null || openProfile != null) {
        if (editingCardPlayer != null) editingCardPlayer = null
        else if (pcPickPurpose != null) pcPickPurpose = null
        else openProfile = null
    }

    // Controller B / BACK steps out of PC picker, Trainer profile, and GTS inbox before leaving the tab.
    CompanionBackHandler(enabled = pcPickPurpose != null) { pcPickPurpose = null }
    CompanionBackHandler(enabled = pcPickPurpose == null && openProfile != null) { openProfile = null }
    CompanionBackHandler(enabled = pcPickPurpose == null && openProfile == null && showInbox) { showInbox = false }

    // Controller X / Y cycles Online Hub sub-tabs (LOBBY / GTS / TRADE / BOARD) without needing to scroll back up.
    CompanionKeyHandler(enabled = pcPickPurpose == null && openProfile == null) { key, repeat ->
        if (repeat) return@CompanionKeyHandler false
        when (key) {
            MenuKey.X -> {
                val tabs = OnlineSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) + 1) % tabs.size]
                showInbox = false
                true
            }
            MenuKey.Y -> {
                val tabs = OnlineSubTab.entries
                subTab = tabs[(tabs.indexOf(subTab) - 1 + tabs.size) % tabs.size]
                showInbox = false
                true
            }
            else -> false
        }
    }

    if (pcPickPurpose != null) {
        PcBoxPickerView(
            title = when (val p = pcPickPurpose!!) {
                is PcPickPurpose.GtsDeposit -> "PICK MON TO DEPOSIT"
                is PcPickPurpose.WonderTrade -> "PICK MON FOR WONDER TRADE"
                is PcPickPurpose.GtsTrade -> "PICK MON TO TRADE"
                is PcPickPurpose.RoomOffer -> "PICK MON TO OFFER (${p.code})"
            },
            slots = pcSlots,
            loading = pcLoading,
            m = m,
            small = small,
            onPick = { handlePcSlotPicked(it) },
            onBack = { pcPickPurpose = null },
            modifier = modifier,
        )
        return
    }

    if (editingCardPlayer != null) {
        val target = editingCardPlayer!!
        TrainerCardEditor(
            player = target,
            saving = savingCard,
            m = m,
            small = small,
            onCancel = { editingCardPlayer = null },
            onSave = { newCard ->
                scope.launch {
                    savingCard = true
                    val saved = withContext(Dispatchers.IO) {
                        runCatching { OnlineHubClient.updateTrainerCard(target.playerId, newCard) }.getOrNull()
                    }
                    savingCard = false
                    if (saved != null) {
                        editingCardPlayer = null
                        openProfile = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.fetchPlayerProfile(target.playerId) }.getOrNull()
                        } ?: openProfile
                        showNotice("Trainer Card saved to PokeFlower Hub!")
                    } else {
                        showNotice("Could not save Trainer Card — check connection.")
                    }
                }
            },
            modifier = modifier,
        )
        return
    }

    if (openProfile != null) {
        TrainerProfileView(
            profile = openProfile!!,
            myPlayerId = playerId,
            m = m,
            small = small,
            onBack = { openProfile = null },
            onEditCard = { p -> editingCardPlayer = p },
            onChallenge = if (openProfile!!.player.playerId != playerId) {
                {
                    val target = openProfile!!.player
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.battleChallenge(playerId, target.playerId) }.getOrDefault(false)
                        }
                        showNotice(if (ok) "Battle challenge sent to ${target.trainerName}!" else "Could not send challenge")
                    }
                }
            } else null,
            modifier = modifier,
        )
        return
    }

    Column(modifier.fillMaxSize()) {
        val onlineStr = health?.let { "${it.onlineCount} ONLINE" } ?: if (offlineError != null) "OFFLINE" else "..."
        OptionTitleWindow(
            title = "ONLINE HUB",
            m = m,
            trailing = onlineStr,
        )
        Spacer(Modifier.height(m.u * 3))

        // Sub-navigation bar matching PokeFlower's OPTION buttons
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(m.u * 2),
        ) {
            OnlineSubTab.entries.forEach { tab ->
                val label = if (tab == OnlineSubTab.GTS && inboxItems.isNotEmpty()) "${tab.label} (${inboxItems.size})" else tab.label
                OptionButton(
                    label = label,
                    m = small,
                    emphasis = subTab == tab,
                    modifier = Modifier.weight(1f).focusStart(subTab == tab),
                    onClick = { subTab = tab; showInbox = false },
                )
            }
            OptionButton(
                label = "CARD",
                m = small,
                emphasis = false,
                onClick = {
                    scope.launch {
                        val prof = withContext(Dispatchers.IO) {
                            if (snapshot.hasData) runCatching { OnlineHubClient.heartbeat(snapshot, status = myStatus) }
                            runCatching { OnlineHubClient.fetchPlayerProfile(playerId) }.getOrNull()
                        }
                        if (prof != null) openProfile = prof
                        else showNotice("Syncing trainer profile — try again in a moment.")
                    }
                },
            )
        }

        if (notice != null) {
            Spacer(Modifier.height(m.u * 2))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(m.u * 2))
                    .background(OptionColors.rowSelected)
                    .padding(horizontal = m.u * 5, vertical = m.u * 2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GbaText(notice!!, OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 2)
                Spacer(Modifier.width(m.u * 4))
                OptionButton("OK", small, onClick = { notice = null })
            }
        }

        Spacer(Modifier.height(m.u * 3))

        if (offlineError != null && health == null) {
            OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().padding(m.u * 8),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    GbaText("CAN'T REACH ONLINE HUB", OptionColors.value, OptionColors.valueShadow, m)
                    Spacer(Modifier.height(m.u * 3))
                    GbaText(offlineError ?: "", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 3)
                    Spacer(Modifier.height(m.u * 6))
                    OptionButton("RETRY", m, emphasis = true, onClick = { refreshAll() })
                }
            }
            return@Column
        }

        when (subTab) {
            OnlineSubTab.LOBBY -> LobbyPane(
                playerId = playerId,
                trainerName = trainerName,
                myStatus = myStatus,
                lobby = lobby,
                battleState = OnlineBattleBridge.state,
                canNativeBattle = itemUse?.canOnlineBattle() == true,
                battleFormat = battleFormat,
                battleLevelRule = battleLevelRule,
                onCycleFormat = { battleFormat = if (battleFormat == "SINGLES") "DOUBLES" else "SINGLES" },
                onCycleLevelRule = { battleLevelRule = if (battleLevelRule == "LV50") "OPEN" else "LV50" },
                chatInput = chatInput,
                onChatInputChange = { chatInput = it },
                onStatusCycle = {
                    val idx = (STATUS_OPTIONS.indexOf(myStatus) + 1) % STATUS_OPTIONS.size
                    myStatus = STATUS_OPTIONS[idx]
                },
                onSendChat = { msg ->
                    val clean = msg.trim()
                    if (clean.isNotEmpty()) {
                        chatInput = ""
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.postChat(playerId, trainerName, clean) }
                            }
                            refreshAll()
                        }
                    }
                },
                onOpenProfile = { pid ->
                    scope.launch {
                        openProfile = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.fetchPlayerProfile(pid) }.getOrNull()
                        }
                    }
                },
                onChallenge = { target ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                OnlineHubClient.battleChallenge(playerId, target.playerId, battleFormat, battleLevelRule)
                            }.getOrDefault(false)
                        }
                        showNotice(if (ok) "Challenged ${target.trainerName} ($battleFormat · $battleLevelRule)!" else "Challenge failed")
                        refreshAll()
                    }
                },
                onRespondChallenge = { ch, accept ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.battleRespond(ch.id, playerId, accept) }.getOrDefault(false)
                        }
                        if (ok && accept) {
                            showNotice("Match accepted! Tap START BATTLE (or use Basement Wi-Fi Club for real DS).")
                        }
                        refreshAll()
                    }
                },
                onStartBattle = { ch ->
                    val use = itemUse
                    if (use == null || !use.canOnlineBattle()) {
                        showNotice("Direct Wi-Fi battles require HeartGold Reloaded running in PokeFlower. Use Basement Wi-Fi Club on hardware.")
                    } else if (snapshot.inBattle) {
                        showNotice("Finish your current battle first!")
                    } else {
                        val oppId = if (ch.fromId == playerId) ch.toId else ch.fromId
                        val oppGender = lobby?.players?.firstOrNull { it.playerId == oppId }?.gender ?: 0
                        scope.launch {
                            OnlineBattleBridge.startMatch(ch, playerId, trainerName, oppGender, use)
                        }
                    }
                },
                onForfeitBattle = {
                    scope.launch {
                        OnlineBattleBridge.forfeit(itemUse)
                        refreshAll()
                    }
                },
                onDismissBattle = { OnlineBattleBridge.dismiss() },
                onReportWin = { ch ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.battleReport(ch.id, playerId) }.getOrDefault(false)
                        }
                        showNotice(if (ok) "Victory recorded on the Leaderboard!" else "Could not record result")
                        refreshAll()
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            OnlineSubTab.GTS -> GtsPane(
                playerId = playerId,
                listings = gtsListings,
                inbox = inboxItems,
                shinyOnly = gtsShinyOnly,
                showInbox = showInbox,
                loading = loading,
                canPc = itemUse?.canOnlinePc() == true,
                onToggleShiny = { gtsShinyOnly = !gtsShinyOnly },
                onToggleInbox = { showInbox = !showInbox },
                onRefresh = { refreshAll() },
                onDeposit = { openPcPicker(PcPickPurpose.GtsDeposit) },
                onWonderTrade = { openPcPicker(PcPickPurpose.WonderTrade) },
                onTradeListing = { l -> openPcPicker(PcPickPurpose.GtsTrade(l)) },
                onCancelListing = { l ->
                    itemUse?.let { use ->
                        scope.launch {
                            val claimed = withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.gtsCancel(l.id, playerId) }.getOrNull()
                            }
                            if (claimed != null) {
                                val (converted, _) = CrossGameMon.convertForTarget(claimed.pk4, claimed.sourceGame, myGameId)
                                val placed = converted?.let { use.placeOnlinePcSuspend(it) }
                                showNotice(
                                    if (placed != null) "Cancelled listing — Pokémon returned to Box ${placed.first + 1}! Save in-game."
                                    else "Cancelled listing, but PC Boxes are full!"
                                )
                                refreshAll()
                            } else {
                                showNotice("Could not cancel GTS listing.")
                            }
                        }
                    }
                },
                onClaimInbox = { item ->
                    itemUse?.let { use ->
                        scope.launch {
                            val claimed = withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.claimInbox(item.id, playerId) }.getOrNull()
                            }
                            if (claimed != null) {
                                val (converted, decision) = CrossGameMon.convertForTarget(claimed.pk4, claimed.sourceGame, myGameId)
                                if (converted == null) {
                                    showNotice(decision.blockReason ?: "Could not convert inbox Pokémon.")
                                } else {
                                    val placed = use.placeOnlinePcSuspend(converted)
                                    val crossTag = if (claimed.sourceGame != myGameId) " [${HubGameId.shortTag(claimed.sourceGame)}→${HubGameId.shortTag(myGameId)}]" else ""
                                    showNotice(
                                        if (placed != null) "Claimed$crossTag ${speciesName(item.species)} into Box ${placed.first + 1}, Slot ${placed.second + 1}! Save in-game."
                                        else "Claimed, but all PC Boxes are full!"
                                    )
                                }
                                refreshAll()
                            } else {
                                showNotice("Could not claim inbox item.")
                            }
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            OnlineSubTab.TRADE -> TradeRoomPane(
                playerId = playerId,
                room = activeRoom,
                codeInput = roomCodeInput,
                onCodeInputChange = { roomCodeInput = it.uppercase().take(4) },
                onCreate = {
                    scope.launch {
                        val code = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.tradeCreate(playerId, trainerName) }.getOrNull()
                        }
                        if (code != null) {
                            activeRoom = withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.tradeState(code, playerId) }.getOrNull()
                            }
                            showNotice("Created Trade Room $code! Share this code with a friend.")
                        } else {
                            showNotice("Could not create room")
                        }
                    }
                },
                onJoin = {
                    if (roomCodeInput.length == 4) {
                        scope.launch {
                            val r = withContext(Dispatchers.IO) {
                                runCatching { OnlineHubClient.tradeJoin(roomCodeInput, playerId, trainerName) }.getOrNull()
                            }
                            if (r != null) activeRoom = r else showNotice("Room $roomCodeInput not found")
                        }
                    }
                },
                onOfferMon = { code -> openPcPicker(PcPickPurpose.RoomOffer(code)) },
                onConfirm = { code ->
                    scope.launch {
                        val updated = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.tradeConfirm(code, playerId) }.getOrNull()
                        }
                        if (updated != null) {
                            activeRoom = updated
                            if (updated.status != "COMPLETED") showNotice("Confirmed! Waiting on partner to confirm...")
                        } else {
                            showNotice("Both trainers must offer a Pokémon first.")
                        }
                    }
                },
                onLeave = {
                    activeRoom?.let { r ->
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { OnlineHubClient.tradeCancel(r.code, playerId) } }
                            activeRoom = null
                            myRoomOfferSlot = null
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            OnlineSubTab.BOARD -> LeaderboardPane(
                entries = leaderboard,
                sort = boardSort,
                gameFilter = boardGame,
                myPlayerId = playerId,
                loading = loading,
                onSort = { boardSort = it },
                onGameFilter = { boardGame = it },
                onOpenProfile = { pid ->
                    scope.launch {
                        openProfile = withContext(Dispatchers.IO) {
                            runCatching { OnlineHubClient.fetchPlayerProfile(pid) }.getOrNull()
                        }
                    }
                },
                m = m,
                small = small,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

@Composable
private fun LobbyPane(
    playerId: String,
    trainerName: String,
    myStatus: String,
    lobby: HubLobbyState?,
    battleState: com.pokedaisy.app.companion.OnlineBattleUiState,
    canNativeBattle: Boolean,
    battleFormat: String,
    battleLevelRule: String,
    onCycleFormat: () -> Unit,
    onCycleLevelRule: () -> Unit,
    chatInput: String,
    onChatInputChange: (String) -> Unit,
    onStatusCycle: () -> Unit,
    onSendChat: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    onChallenge: (HubPlayer) -> Unit,
    onRespondChallenge: (HubBattleChallenge, Boolean) -> Unit,
    onStartBattle: (HubBattleChallenge) -> Unit,
    onForfeitBattle: () -> Unit,
    onDismissBattle: () -> Unit,
    onReportWin: (HubBattleChallenge) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            // Status + Battle Rule strip
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(u * 2),
            ) {
                GbaText("$trainerName · $myStatus", OptionColors.value, OptionColors.valueShadow, small, Modifier.weight(1f), maxLines = 1)
                OptionButton(battleFormat, small, onClick = onCycleFormat)
                OptionButton(battleLevelRule, small, onClick = onCycleLevelRule)
                OptionButton("ST: $myStatus", small, onClick = onStatusCycle)
            }
            Spacer(Modifier.height(u * 3))

            // Active PokeFlower Battle Room Card
            if (battleState.phase != OnlineBattlePhase.IDLE) {
                val activeColor = when (battleState.phase) {
                    OnlineBattlePhase.FINISHED -> Color(0xFF1F4B2C)
                    OnlineBattlePhase.ERROR -> Color(0xFF4B2222)
                    else -> OptionColors.rowSelected
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(activeColor)
                        .padding(u * 3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        GbaText(
                            "BATTLE ROOM: vs ${battleState.opponentName.ifBlank { "Rival" }}",
                            OptionColors.value,
                            OptionColors.valueShadow,
                            small,
                        )
                        GbaText(
                            "${battleState.format} · ${battleState.levelRule} · ${battleState.statusText}",
                            OptionColors.label,
                            OptionColors.labelShadow,
                            small,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(u * 2))
                    if (battleState.phase == OnlineBattlePhase.FINISHED || battleState.phase == OnlineBattlePhase.ERROR) {
                        OptionButton("DISMISS", small, emphasis = true, onClick = onDismissBattle)
                    } else {
                        OptionButton("FORFEIT", small, onClick = onForfeitBattle)
                    }
                }
                Spacer(Modifier.height(u * 2))
            }

            // Pending / Accepted Battle Challenges
            val challenges = lobby?.challenges.orEmpty()
            if (challenges.isNotEmpty()) {
                challenges.forEach { ch ->
                    val incoming = ch.toId == playerId
                    val isRoomRunning = battleState.phase != OnlineBattlePhase.IDLE && battleState.challengeId == ch.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(u * 2))
                            .background(OptionColors.rowSelected)
                            .padding(u * 3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            val title = if (ch.status == "ACCEPTED") {
                                "MATCH READY: ${ch.fromName} vs ${ch.toName}"
                            } else if (incoming) {
                                "${ch.fromName} CHALLENGED YOU!"
                            } else {
                                "WAITING ON ${ch.toName}..."
                            }
                            GbaText(title, OptionColors.value, OptionColors.valueShadow, small)
                            GbaText(
                                "${ch.format} · ${ch.levelRule} · Online or Basement Club",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                            )
                        }
                        if (ch.status == "PENDING" && incoming) {
                            OptionButton("ACCEPT", small, emphasis = true, onClick = { onRespondChallenge(ch, true) })
                            Spacer(Modifier.width(u * 2))
                            OptionButton("NO", small, onClick = { onRespondChallenge(ch, false) })
                        } else if (ch.status == "ACCEPTED" && !isRoomRunning) {
                            if (canNativeBattle) {
                                OptionButton("START", small, emphasis = true, onClick = { onStartBattle(ch) })
                                Spacer(Modifier.width(u * 2))
                            }
                            OptionButton("WIN", small, emphasis = !canNativeBattle, onClick = { onReportWin(ch) })
                        }
                    }
                    Spacer(Modifier.height(u * 2))
                }
            }

            // Online Trainers
            val players = lobby?.players.orEmpty()
            GbaText("ONLINE TRAINERS (${players.size})", OptionColors.muted, OptionColors.mutedShadow, small)
            Spacer(Modifier.height(u * 2))
            LazyColumn(Modifier.fillMaxWidth().weight(0.48f)) {
                if (players.isEmpty()) {
                    item {
                        GbaText("No other trainers online right now.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 3))
                    }
                } else {
                    items(players, key = { it.playerId }) { p ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .focusRow()
                                .soundClickable { onOpenProfile(p.playerId) }
                                .menuFocusAction(true) { onOpenProfile(p.playerId) }
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2, horizontal = u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                            Spacer(Modifier.width(u * 3))
                            Column(Modifier.weight(1f)) {
                                GbaText("${p.trainerName} [${HubGameId.shortTag(p.gameId)}] · ${p.badgeCount}/16", OptionColors.label, OptionColors.labelShadow, small)
                                val sub = buildString {
                                    if (p.currentLocation.isNotBlank()) append(p.currentLocation)
                                    if (p.battleWins + p.battleLosses > 0) {
                                        if (isNotEmpty()) append(" · ")
                                        append("${p.battleWins}W-${p.battleLosses}L")
                                    }
                                    if (p.status != "ONLINE") {
                                        if (isNotEmpty()) append(" · ")
                                        append(p.status)
                                    }
                                }
                                if (sub.isNotEmpty()) GbaText(sub, OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                            }
                            if (p.playerId != playerId) {
                                OptionButton("BATTLE", small, onClick = { onChallenge(p) })
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(u * 3))
            GbaText("GLOBAL CHAT", OptionColors.muted, OptionColors.mutedShadow, small)
            Spacer(Modifier.height(u * 2))

            // Chat feed
            val chat = lobby?.chat.orEmpty()
            LazyColumn(Modifier.fillMaxWidth().weight(0.52f)) {
                if (chat.isEmpty()) {
                    item {
                        GbaText("Say hi to the server!", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 2))
                    }
                } else {
                    items(chat, key = { it.id }) { msg ->
                        Row(Modifier.fillMaxWidth().padding(vertical = u)) {
                            GbaText("[${msg.badgeCount}] ${msg.trainerName}: ", OptionColors.value, OptionColors.valueShadow, small)
                            GbaText(msg.message, OptionColors.label, OptionColors.labelShadow, small, Modifier.weight(1f), maxLines = 2)
                        }
                    }
                }
            }

            Spacer(Modifier.height(u * 2))
            // Quick preset buttons (handheld-friendly)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                QUICK_CHATS.forEach { preset ->
                    OptionButton(preset, small, modifier = Modifier.weight(1f), onClick = { onSendChat(preset) })
                }
            }
            Spacer(Modifier.height(u * 2))
            // Custom text input
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OptionTextField(
                    value = chatInput,
                    onValueChange = { onChatInputChange(it.take(120)) },
                    m = small,
                    placeholder = "Type message...",
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(u * 2))
                OptionButton("SEND", small, emphasis = true, onClick = { onSendChat(chatInput) })
            }
        }
    }
}

@Composable
private fun GtsPane(
    playerId: String,
    listings: List<HubGtsListing>,
    inbox: List<HubInboxItem>,
    shinyOnly: Boolean,
    showInbox: Boolean,
    loading: Boolean,
    canPc: Boolean,
    onToggleShiny: () -> Unit,
    onToggleInbox: () -> Unit,
    onRefresh: () -> Unit,
    onDeposit: () -> Unit,
    onWonderTrade: () -> Unit,
    onTradeListing: (HubGtsListing) -> Unit,
    onCancelListing: (HubGtsListing) -> Unit,
    onClaimInbox: (HubInboxItem) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(Modifier.fillMaxSize().padding(u * 4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                OptionButton(
                    if (shinyOnly) "SHINY" else "ALL",
                    small,
                    emphasis = shinyOnly,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleShiny,
                )
                OptionButton(
                    if (showInbox) "GTS" else "INBOX (${inbox.size})",
                    small,
                    emphasis = showInbox || inbox.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = onToggleInbox,
                )
                if (canPc) {
                    OptionButton("DEPOSIT", small, emphasis = true, modifier = Modifier.weight(1f), onClick = onDeposit)
                    OptionButton("WONDER", small, modifier = Modifier.weight(1f), onClick = onWonderTrade)
                } else {
                    OptionButton("REFRESH", small, onClick = onRefresh)
                }
            }
            Spacer(Modifier.height(u * 3))

            if (showInbox) {
                GbaText("TRADE INBOX (GTS & WONDER TRADE)", OptionColors.muted, OptionColors.mutedShadow, small)
                Spacer(Modifier.height(u * 2))
                if (inbox.isEmpty()) {
                    GbaText("No Pokémon waiting in your inbox.", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 4))
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(inbox, key = { it.id }) { item ->
                            val sp = item.nickname.ifBlank { speciesName(item.species) }
                            val star = if (item.shiny) " ★" else ""
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                    .padding(vertical = u * 3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    GbaText("$sp$star  Lv.${item.level}  [${HubGameId.shortTag(item.sourceGame)}]", OptionColors.label, OptionColors.labelShadow, small)
                                    GbaText("${item.source} from ${item.fromName}", OptionColors.muted, OptionColors.mutedShadow, small)
                                }
                                if (canPc) {
                                    OptionButton("CLAIM", small, emphasis = true, onClick = { onClaimInbox(item) })
                                }
                            }
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    GbaText(
                        if (loading) "LOADING GTS..." else "LIVE GTS LISTINGS (${listings.size})",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                    )
                    OptionButton("REFRESH", small, onClick = onRefresh)
                }
                Spacer(Modifier.height(u * 2))
                if (listings.isEmpty() && !loading) {
                    GbaText(
                        "No open GTS listings right now. Tap DEPOSIT to list a PC Box Pokémon or WONDER for Wonder Trade!",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        Modifier.padding(u * 4),
                        maxLines = 3,
                    )
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(listings, key = { it.id }) { l ->
                            val sp = l.nickname.ifBlank { speciesName(l.species) }
                            val star = if (l.shiny) " ★" else ""
                            val want = if (l.wantSpecies > 0) "${speciesName(l.wantSpecies)} Lv.${l.wantMinLevel}-${l.wantMaxLevel}" else "Any Pokémon"
                            val isMine = l.sellerId == playerId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                    .padding(vertical = u * 3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    GbaText("$sp$star  Lv.${l.level} [${HubGameId.shortTag(l.sourceGame)}] · ${l.sellerName}", OptionColors.label, OptionColors.labelShadow, small)
                                    GbaText("Wants: $want", OptionColors.muted, OptionColors.mutedShadow, small)
                                    if (l.note.isNotBlank()) {
                                        GbaText("\"${l.note}\"", OptionColors.muted, OptionColors.mutedShadow, small, maxLines = 1)
                                    }
                                }
                                if (canPc) {
                                    if (isMine) {
                                        OptionButton("CANCEL", small, onClick = { onCancelListing(l) })
                                    } else {
                                        OptionButton("TRADE", small, emphasis = true, onClick = { onTradeListing(l) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TradeRoomPane(
    playerId: String,
    room: HubTradeRoom?,
    codeInput: String,
    onCodeInputChange: (String) -> Unit,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
    onOfferMon: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onLeave: () -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        Column(
            Modifier.fillMaxSize().padding(u * 6),
            verticalArrangement = Arrangement.spacedBy(u * 4),
        ) {
            if (room == null) {
                GbaText("DIRECT LINK TRADE ROOM", OptionColors.value, OptionColors.valueShadow, m)
                GbaText(
                    "Create a 4-letter room code to trade directly with a friend from anywhere in the overworld.",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 3,
                )
                OptionButton("CREATE ROOM", m, emphasis = true, onClick = onCreate)
                Spacer(Modifier.height(u * 2))
                GbaText("OR JOIN WITH CODE:", OptionColors.muted, OptionColors.mutedShadow, small)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OptionTextField(
                        value = codeInput,
                        onValueChange = onCodeInputChange,
                        m = small,
                        placeholder = "4-LETTER CODE",
                        code = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(u * 3))
                    OptionButton("JOIN", small, emphasis = codeInput.length == 4, onClick = onJoin)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    GbaText("ROOM ${room.code} · ${room.status}", OptionColors.value, OptionColors.valueShadow, m)
                    OptionButton("LEAVE", small, onClick = onLeave)
                }
                GbaText("HOST: ${room.hostName}${if (room.hostId == playerId) " (YOU)" else ""}", OptionColors.label, OptionColors.labelShadow, small)
                GbaText(
                    "OFFER: ${room.hostOffer?.let { "${it.name} Lv.${it.level}" } ?: "None yet"}${if (room.hostConfirmed) " [READY]" else ""}",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
                Spacer(Modifier.height(u * 2))
                GbaText("GUEST: ${room.guestName ?: "Waiting for partner..."}${if (room.guestId == playerId) " (YOU)" else ""}", OptionColors.label, OptionColors.labelShadow, small)
                GbaText(
                    "OFFER: ${room.guestOffer?.let { "${it.name} Lv.${it.level}" } ?: "None yet"}${if (room.guestConfirmed) " [READY]" else ""}",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                )
                if (room.status == "WAITING" || room.status == "OPEN") {
                    Spacer(Modifier.height(u * 3))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
                        OptionButton("OFFER MON", small, modifier = Modifier.weight(1f), onClick = { onOfferMon(room.code) })
                        if (room.hostOffer != null && room.guestOffer != null) {
                            OptionButton("CONFIRM TRADE", small, emphasis = true, modifier = Modifier.weight(1f), onClick = { onConfirm(room.code) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LeaderboardPane(
    entries: List<HubPlayer>,
    sort: String,
    gameFilter: String,
    myPlayerId: String,
    loading: Boolean,
    onSort: (String) -> Unit,
    onGameFilter: (String) -> Unit,
    onOpenProfile: (String) -> Unit,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    OptionListWindow(m, modifier) {
        LazyColumn(
            Modifier.fillMaxSize().padding(u * 3),
            verticalArrangement = Arrangement.spacedBy(u * 2),
        ) {
            item(key = "game_tabs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                    listOf(
                        HubGameId.HGRELOADED to "HGRL",
                        HubGameId.BOUNDLESS_BLACK2 to "BB2",
                        "all" to "ALL",
                    ).forEach { (gKey, gLabel) ->
                        OptionButton(
                            label = gLabel,
                            m = small,
                            emphasis = gameFilter == gKey,
                            modifier = Modifier.weight(1f),
                            onClick = { onGameFilter(gKey) },
                        )
                    }
                }
            }
            item(key = "sort_tabs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 1.5f)) {
                    LEADERBOARD_SORTS.forEach { (key, label) ->
                        OptionButton(
                            label = label,
                            m = small,
                            emphasis = sort == key,
                            modifier = Modifier.weight(1f),
                            onClick = { onSort(key) },
                        )
                    }
                }
            }
            item(key = "hint") {
                GbaText(
                    if (loading) "LOADING LEADERBOARD..." else "TAP A TRAINER FOR CARD & GYM TEAMS",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    maxLines = 1,
                )
            }
            if (entries.isEmpty() && !loading) {
                item(key = "empty") {
                    GbaText("No trainers ranked yet. Sync your save to claim #1!", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 4))
                }
            } else {
                items(entries, key = { it.playerId }) { e ->
                    val isMe = e.playerId == myPlayerId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .focusRow(selected = isMe)
                            .soundClickable { onOpenProfile(e.playerId) }
                            .menuFocusAction(true) { onOpenProfile(e.playerId) }
                            .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                            .padding(vertical = u * 3, horizontal = u * 2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GbaText("#${e.rank}", OptionColors.value, OptionColors.valueShadow, m, Modifier.width(u * 28))
                        if (e.online) {
                            Box(Modifier.size(u * 4).clip(CircleShape).background(Color(0xFF38C858)))
                            Spacer(Modifier.width(u * 2))
                        }
                        Column(Modifier.weight(1f)) {
                            val gTag = if (gameFilter == "all") " [${HubGameId.shortTag(e.gameId)}]" else ""
                            GbaText(
                                "${e.trainerName}$gTag${if (isMe) " (YOU)" else ""}",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                            )
                            val hours = e.playMinutes / 60
                            val mins = e.playMinutes % 60
                            GbaText(
                                "Badges ${e.badgeCount}/16 · ${e.battleWins}W-${e.battleLosses}L · Dex ${e.pokedexCaught} · ${hours}h${mins}m",
                                OptionColors.muted,
                                OptionColors.mutedShadow,
                                small,
                                maxLines = 1,
                            )
                        }
                        val metric = when (sort) {
                            "wins" -> "${e.battleWins}W"
                            "dex" -> "${e.pokedexCaught}"
                            "playtime" -> "${e.playMinutes / 60}h"
                            "trades" -> "${e.tradesCompleted}"
                            else -> "${e.badgeCount}/16"
                        }
                        GbaText(metric, OptionColors.value, OptionColors.valueShadow, small)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrainerProfileView(
    profile: HubPlayerProfile,
    myPlayerId: String,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onBack: () -> Unit,
    onEditCard: (HubPlayer) -> Unit,
    onChallenge: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val trainers = remember(profile) {
        profile.linkedTrainers.ifEmpty { listOf(profile) }
    }
    var selectedIdx by remember(profile) { mutableStateOf(0) }
    val active = trainers.getOrElse(selectedIdx) { profile }
    val p = active.player
    val isMyAccount = p.playerId == myPlayerId || (p.accountId.isNotBlank() && p.accountId == OnlineHubClient.accountId)
    val badgeDefs = remember(p.gameId) { badgeDefsForGame(p.gameId) }
    val clearByBadge = remember(active.gymClears) { active.gymClears.associateBy { it.badgeIndex } }

    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(
            title = "${p.trainerName.uppercase()} [${HubGameId.shortTag(p.gameId)}]",
            m = m,
            trailing = "${p.badgeCount}/${badgeDefs.size} BADGES",
        )
        Spacer(Modifier.height(u * 3))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
            OptionButton("BACK", small, onClick = onBack)
            if (isMyAccount) {
                OptionButton("EDIT CARD", small, emphasis = true, onClick = { onEditCard(p) })
            } else if (onChallenge != null) {
                OptionButton("CHALLENGE TO BATTLE", small, emphasis = true, onClick = onChallenge)
            }
        }
        if (trainers.size > 1) {
            Spacer(Modifier.height(u * 3))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                trainers.forEachIndexed { idx, t ->
                    val tp = t.player
                    OptionButton(
                        label = "${HubGameId.shortTag(tp.gameId)}: ${tp.trainerName}",
                        m = small,
                        emphasis = idx == selectedIdx,
                        modifier = Modifier.weight(1f),
                        onClick = { selectedIdx = idx },
                    )
                }
            }
        }
        Spacer(Modifier.height(u * 3))

        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            val profileScroll = rememberScrollState()
            val profileScope = rememberCoroutineScope()
            val cardInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val cardFocused by cardInteraction.collectIsFocusedAsState()
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(profileScroll)
                    .padding(u * 4),
                verticalArrangement = Arrangement.spacedBy(u * 4),
            ) {
                // Visual PokeCharms-style Trainer Card (focusable so D-pad UP/DOWN scrolls the profile)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .gbaFocusRing(cardFocused, RoundedCornerShape(u * 6))
                        .onPreviewKeyEvent { e ->
                            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> {
                                    if (profileScroll.canScrollForward) {
                                        profileScope.launch { profileScroll.animateScrollTo((profileScroll.value + 160).coerceAtMost(profileScroll.maxValue)) }
                                        true
                                    } else false
                                }
                                androidx.compose.ui.input.key.Key.DirectionUp -> {
                                    if (profileScroll.canScrollBackward) {
                                        profileScope.launch { profileScroll.animateScrollTo((profileScroll.value - 160).coerceAtLeast(0)) }
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        }
                        .focusable(interactionSource = cardInteraction),
                ) {
                    PokeCharmsTrainerCard(player = p, m = m, small = small)
                }

                if (p.currentLocation.isNotBlank()) {
                    GbaText("CURRENT LOCATION: ${p.currentLocation}", OptionColors.muted, OptionColors.mutedShadow, small)
                }

                // Teams Used to Win Gyms
                GbaText("TEAMS USED TO WIN GYMS", OptionColors.value, OptionColors.valueShadow, small)
                if (active.gymClears.isEmpty()) {
                    GbaText(
                        "Gym clear teams are automatically recorded as badges are earned while playing in PokeFlower!",
                        OptionColors.muted,
                        OptionColors.mutedShadow,
                        small,
                        maxLines = 3,
                    )
                } else {
                    badgeDefs.forEach { b ->
                        val clear = clearByBadge[b.index] ?: return@forEach
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 2),
                        ) {
                            GbaText(
                                "${b.name} Badge — ${b.leader} (${b.region})",
                                OptionColors.label,
                                OptionColors.labelShadow,
                                small,
                            )
                            TeamSummaryRow(clear.team, small, u)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamSummaryRow(team: List<HubMonSummary>, small: GbaTextMetrics, u: androidx.compose.ui.unit.Dp) {
    val line = team.joinToString(" · ") { mon ->
        val star = if (mon.shiny) "★" else ""
        "${mon.name}$star Lv.${mon.level}"
    }
    GbaText(line, OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(top = u), maxLines = 3)
}

@Composable
private fun PcBoxPickerView(
    title: String,
    slots: List<Gen4PcSlot>,
    loading: Boolean,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onPick: (Gen4PcSlot) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(title = title, m = m, trailing = "${slots.size} IN PC")
        Spacer(Modifier.height(u * 3))
        OptionButton("BACK", small, onClick = onBack)
        Spacer(Modifier.height(u * 3))
        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            if (loading) {
                GbaText("Reading PC Boxes...", OptionColors.muted, OptionColors.mutedShadow, small, Modifier.padding(u * 6))
            } else if (slots.isEmpty()) {
                GbaText(
                    "No Pokémon found in your PC Boxes. Deposit a Pokémon into your PC first!",
                    OptionColors.muted,
                    OptionColors.mutedShadow,
                    small,
                    Modifier.padding(u * 6),
                    maxLines = 3,
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(u * 4)) {
                    items(slots, key = { "${it.box}_${it.slot}_${it.personality}" }) { mon ->
                        val name = mon.nickname.ifBlank { speciesName(mon.species) }
                        val star = if (mon.shiny) " ★" else ""
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .focusRow()
                                .soundClickable { onPick(mon) }
                                .menuFocusAction(true) { onPick(mon) }
                                .drawBehind { drawRowDivider(OptionColors.divider, u.toPx(), 2 * u.toPx()) }
                                .padding(vertical = u * 3, horizontal = u * 2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                GbaText("$name$star  Lv.${mon.level}", OptionColors.label, OptionColors.labelShadow, small)
                                GbaText("Box ${mon.box + 1} · Slot ${mon.slot + 1}", OptionColors.muted, OptionColors.mutedShadow, small)
                            }
                            OptionButton("PICK", small, emphasis = true, onClick = { onPick(mon) })
                        }
                    }
                }
            }
        }
    }
}
