package com.pokedaisy.app.companion

import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.Gen4PcSlot
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.data.MonView
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.speciesName
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Default public HeartGold Reloaded WFC + Online Hub server (Oracle Cloud, port 80 /api/v1). */
const val DEFAULT_ONLINE_HUB_URL = "http://150.136.49.161"

data class HubBadgeDef(val index: Int, val name: String, val leader: String, val region: String)

val HGSS_BADGE_DEFS = listOf(
    HubBadgeDef(0, "Zephyr", "Falkner", "Johto"),
    HubBadgeDef(1, "Hive", "Bugsy", "Johto"),
    HubBadgeDef(2, "Plain", "Whitney", "Johto"),
    HubBadgeDef(3, "Fog", "Morty", "Johto"),
    HubBadgeDef(4, "Storm", "Chuck", "Johto"),
    HubBadgeDef(5, "Mineral", "Jasmine", "Johto"),
    HubBadgeDef(6, "Glacier", "Pryce", "Johto"),
    HubBadgeDef(7, "Rising", "Clair", "Johto"),
    HubBadgeDef(8, "Boulder", "Brock", "Kanto"),
    HubBadgeDef(9, "Cascade", "Misty", "Kanto"),
    HubBadgeDef(10, "Thunder", "Lt. Surge", "Kanto"),
    HubBadgeDef(11, "Rainbow", "Erika", "Kanto"),
    HubBadgeDef(12, "Soul", "Janine", "Kanto"),
    HubBadgeDef(13, "Marsh", "Sabrina", "Kanto"),
    HubBadgeDef(14, "Volcano", "Blaine", "Kanto"),
    HubBadgeDef(15, "Earth", "Blue", "Kanto"),
)

val BB2_BADGE_DEFS = listOf(
    HubBadgeDef(0, "Basic", "Cheren", "Unova"),
    HubBadgeDef(1, "Toxic", "Roxie", "Unova"),
    HubBadgeDef(2, "Insect", "Burgh", "Unova"),
    HubBadgeDef(3, "Bolt", "Elesa", "Unova"),
    HubBadgeDef(4, "Quake", "Clay", "Unova"),
    HubBadgeDef(5, "Jet", "Skyla", "Unova"),
    HubBadgeDef(6, "Legend", "Drayden", "Unova"),
    HubBadgeDef(7, "Wave", "Marlon", "Unova"),
    HubBadgeDef(8, "Zephyr", "Falkner", "Johto"),
    HubBadgeDef(9, "Hive", "Bugsy", "Johto"),
    HubBadgeDef(10, "Plain", "Whitney", "Johto"),
    HubBadgeDef(11, "Fog", "Morty", "Johto"),
    HubBadgeDef(12, "Storm", "Chuck", "Johto"),
    HubBadgeDef(13, "Mineral", "Jasmine", "Johto"),
    HubBadgeDef(14, "Glacier", "Pryce", "Johto"),
    HubBadgeDef(15, "Rising", "Clair", "Johto"),
)

fun badgeDefsForGame(gameId: String): List<HubBadgeDef> =
    if (gameId == HubGameId.BOUNDLESS_BLACK2) BB2_BADGE_DEFS else HGSS_BADGE_DEFS

data class HubMonSummary(
    val species: Int,
    val name: String,
    val level: Int,
    val shiny: Boolean = false,
    val moves: List<String> = emptyList(),
)

data class HubTrainerCard(
    val template: String = "CLASSIC_HGSS",
    val theme: String = "HEARTGOLD",
    val avatar: String = "POKEFLOWER",
    /** "AUTO" reflects the in-game player sprite selector when available; "PRESET" forces [avatar]. */
    val avatarSource: String = "AUTO",
    /** Optional in-game player sprite ID (for future HgReloaded / Boundless Black 2 sprite selectors; -1 = unset). */
    val playerSpriteId: Int = -1,
    val trainerClass: String = "Ace Trainer",
    val favoriteType: String = "FIRE",
    val motto: String = "",
)

data class HubPlayer(
    val playerId: String,
    val gameId: String = HubGameId.HGRELOADED,
    val accountId: String = "",
    val trainerName: String,
    val trainerId: Int,
    val badgesMask: Int,
    val badgeCount: Int,
    val pokedexCaught: Int,
    val pokedexSeen: Int = 0,
    val playMinutes: Int = 0,
    val currentLocation: String = "",
    val status: String = "ONLINE",
    val online: Boolean = false,
    val battleWins: Int = 0,
    val battleLosses: Int = 0,
    val winStreak: Int = 0,
    val bestStreak: Int = 0,
    val tradesCompleted: Int = 0,
    val shiniesCaught: Int = 0,
    val gymClearsRecorded: Int = 0,
    val friendCode: String = "",
    val rank: Int = 0,
    val gender: Int = 0,
    val party: List<HubMonSummary> = emptyList(),
    val card: HubTrainerCard = HubTrainerCard(),
)

data class HubGymClear(
    val badgeIndex: Int,
    val badgeName: String,
    val gymLeader: String,
    val region: String,
    val clearedAt: Long,
    val playMinutes: Int,
    val team: List<HubMonSummary>,
)

data class HubPlayerProfile(
    val player: HubPlayer,
    val gymClears: List<HubGymClear>,
    val linkedTrainers: List<HubPlayerProfile> = emptyList(),
)

data class HubChatMessage(
    val id: Int,
    val playerId: String,
    val trainerName: String,
    val badgeCount: Int,
    val message: String,
    val createdAt: Long,
)

data class HubBattleChallenge(
    val id: Int,
    val fromId: String,
    val fromName: String,
    val fromFc: String,
    val toId: String,
    val toName: String,
    val toFc: String,
    val format: String,
    val levelRule: String,
    val status: String,
)

data class HubLobbyState(
    val players: List<HubPlayer>,
    val chat: List<HubChatMessage>,
    val challenges: List<HubBattleChallenge>,
)

data class HubGtsListing(
    val id: Int,
    val sellerId: String,
    val sellerName: String,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int,
    val form: Int,
    val level: Int,
    val shiny: Boolean,
    val nickname: String,
    val abilityName: String,
    val natureName: String,
    val moves: List<String>,
    val wantSpecies: Int,
    val wantMinLevel: Int,
    val wantMaxLevel: Int,
    val note: String,
)

data class HubInboxItem(
    val id: Int,
    val source: String,
    val sourceGame: String = HubGameId.HGRELOADED,
    val fromName: String,
    val species: Int,
    val level: Int,
    val shiny: Boolean,
    val nickname: String,
)

data class HubTradeRoom(
    val code: String,
    val status: String,
    val hostId: String,
    val hostName: String,
    val guestId: String?,
    val guestName: String?,
    val hostOffer: HubMonSummary?,
    val guestOffer: HubMonSummary?,
    val hostConfirmed: Boolean,
    val guestConfirmed: Boolean,
    val receivedPk4B64: String? = null,
    val receivedSourceGame: String? = null,
)

data class HubWonderResult(
    val ok: Boolean,
    val matched: Boolean,
    val receivedPk4: ByteArray? = null,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int = 0,
    val level: Int = 1,
    val fromName: String = "",
)

data class HubGtsTradeResult(
    val ok: Boolean,
    val receivedPk4: ByteArray? = null,
    val sourceGame: String = HubGameId.HGRELOADED,
    val species: Int = 0,
    val fromName: String = "",
    val error: String? = null,
)

data class HubClaimResult(
    val pk4: ByteArray,
    val sourceGame: String = HubGameId.HGRELOADED,
)

data class HubHealth(
    val onlineCount: Int,
    val totalTrainers: Int,
    val gtsOpen: Int,
    val wonderPool: Int,
    val activeTradeRooms: Int,
)

data class HubBattleSession(
    val challengeId: Int,
    val status: String,
    val isHost: Boolean,
    val hostId: String,
    val guestId: String,
    val format: String,
    val levelRule: String,
    val baseSeed: Long,
    val hostReady: Boolean,
    val guestReady: Boolean,
    val opponentName: String,
    val oppPartyPk4: List<ByteArray>,
    val winnerId: String?,
    val turnReady: Boolean = false,
    val turnSeed: Long = 0L,
    val remoteActionHex: String = "",
)

data class HubBattleTurnResult(
    val ok: Boolean,
    val status: String,
    val bothReady: Boolean,
    val remoteActionHex: String,
    val turnSeed: Long,
)

data class HubHeartbeatResult(
    val inboxCount: Int,
    val pendingBattles: Int,
)

/**
 * Cross-platform Ktor JSON client for the HeartGold Reloaded Online Hub API.
 * Works identically on Android, iOS, and Desktop without platform-specific HTTP glue.
 */
object OnlineHubClient {
    var baseUrl: String = DEFAULT_ONLINE_HUB_URL
    /** Persistent PokeFlower account ID linking multiple trainers (HgReloaded + Boundless Black 2) under one profile. */
    var accountId: String = ""

    private val client by lazy {
        HttpClient {
            install(HttpTimeout) {
                connectTimeoutMillis = 6_000
                requestTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        }
    }

    /** Hub game identifier for the running ROM (`hgreloaded` or `boundless_black2`). */
    fun gameIdFor(snapshot: SnapshotView): String = when (snapshot.game) {
        GameKind.BLACK2, GameKind.WHITE2, GameKind.BLACK, GameKind.WHITE -> HubGameId.BOUNDLESS_BLACK2
        else -> HubGameId.HGRELOADED
    }

    /** Stable trainer identifier derived from game + live save Trainer ID + Name. */
    fun playerIdFor(snapshot: SnapshotView): String {
        val tid = snapshot.trainerId
        val rawName = (snapshot.trainerName ?: "Trainer")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .ifEmpty { "trainer" }
        val prefix = if (gameIdFor(snapshot) == HubGameId.BOUNDLESS_BLACK2) "bb2" else "hgrl"
        return "${prefix}_${tid}_$rawName"
    }

    fun trainerNameFor(snapshot: SnapshotView): String =
        snapshot.trainerName?.takeIf { it.isNotBlank() } ?: "Trainer"

    fun badgesMaskFor(snapshot: SnapshotView): Int = snapshot.badgesMask and 0xFFFF

    fun partySummaries(party: List<MonView>): List<HubMonSummary> = party.take(6).map { m ->
        HubMonSummary(
            species = m.species,
            name = m.name,
            level = m.level,
            shiny = m.shiny,
            moves = m.moves.map { it.name }.take(4),
        )
    }

    private fun JsonObject.str(k: String, d: String = ""): String =
        (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: d

    private fun JsonObject.int(k: String, d: Int = 0): Int =
        (this[k] as? JsonPrimitive)?.intOrNull ?: d

    private fun JsonObject.lng(k: String, d: Long = 0L): Long =
        (this[k] as? JsonPrimitive)?.longOrNull ?: d

    private fun JsonObject.bool(k: String, d: Boolean = false): Boolean =
        (this[k] as? JsonPrimitive)?.booleanOrNull ?: d

    private fun parseMon(o: JsonObject): HubMonSummary = HubMonSummary(
        species = o.int("species"),
        name = o.str("name", "#${o.int("species")}"),
        level = o.int("level", 1),
        shiny = o.bool("shiny"),
        moves = (o["moves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
    )

    private fun parseCard(o: JsonObject?, gameId: String): HubTrainerCard {
        val defTheme = if (gameId == HubGameId.BOUNDLESS_BLACK2) "BOUNDLESS" else "HEARTGOLD"
        val defTemplate = if (gameId == HubGameId.BOUNDLESS_BLACK2) "MODERN_BW2" else "CLASSIC_HGSS"
        if (o == null || o.isEmpty()) return HubTrainerCard(template = defTemplate, theme = defTheme)
        return HubTrainerCard(
            template = o.str("template", defTemplate),
            theme = o.str("theme", defTheme),
            avatar = o.str("avatar", "POKEFLOWER"),
            avatarSource = o.str("avatar_source", "AUTO"),
            playerSpriteId = o.int("player_sprite_id", -1),
            trainerClass = o.str("trainer_class", "Ace Trainer"),
            favoriteType = o.str("favorite_type", "FIRE"),
            motto = o.str("motto", ""),
        )
    }

    private fun parsePlayer(o: JsonObject): HubPlayer {
        val gId = o.str("game_id", HubGameId.HGRELOADED)
        return HubPlayer(
            playerId = o.str("player_id"),
            gameId = gId,
            accountId = o.str("account_id"),
            trainerName = o.str("trainer_name", "Trainer"),
            trainerId = o.int("trainer_id"),
            badgesMask = o.int("badges_mask"),
            badgeCount = o.int("badge_count"),
            pokedexCaught = o.int("pokedex_caught"),
            pokedexSeen = o.int("pokedex_seen"),
            playMinutes = o.int("play_minutes"),
            currentLocation = o.str("current_location"),
            status = o.str("status", "ONLINE"),
            online = o.bool("online", true),
            battleWins = o.int("battle_wins"),
            battleLosses = o.int("battle_losses"),
            winStreak = o.int("win_streak"),
            bestStreak = o.int("best_streak"),
            tradesCompleted = o.int("trades_completed"),
            shiniesCaught = o.int("shinies_caught"),
            gymClearsRecorded = o.int("gym_clears_recorded"),
            friendCode = o.str("friend_code"),
            rank = o.int("rank"),
            gender = o.int("gender"),
            party = (o["party"] as? JsonArray)?.mapNotNull { runCatching { parseMon(it.jsonObject) }.getOrNull() }.orEmpty(),
            card = parseCard(o["card"] as? JsonObject, gId),
        )
    }

    private suspend fun getJson(path: String): JsonObject {
        val raw: String = client.get(baseUrl.trimEnd('/') + path).body()
        return Json.parseToJsonElement(raw).jsonObject
    }

    private suspend fun postJson(path: String, body: JsonObject): JsonObject {
        val raw: String = client.post(baseUrl.trimEnd('/') + path) {
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }.body()
        return Json.parseToJsonElement(raw).jsonObject
    }

    suspend fun health(): HubHealth {
        val o = getJson("/api/v1/health")
        return HubHealth(
            onlineCount = o.int("online_count"),
            totalTrainers = o.int("total_trainers"),
            gtsOpen = o.int("gts_open"),
            wonderPool = o.int("wonder_pool"),
            activeTradeRooms = o.int("active_trade_rooms"),
        )
    }

    suspend fun heartbeat(
        snapshot: SnapshotView,
        status: String = "ONLINE",
        newGymClears: List<Pair<Int, List<HubMonSummary>>> = emptyList(),
    ): HubHeartbeatResult {
        val party = partySummaries(snapshot.party)
        val shinies = snapshot.party.count { it.shiny }
        val gameId = gameIdFor(snapshot)
        val payload = buildJsonObject {
            put("player_id", playerIdFor(snapshot))
            put("game_id", gameId)
            if (accountId.isNotBlank()) put("account_id", accountId)
            put("trainer_name", trainerNameFor(snapshot))
            put("trainer_id", snapshot.trainerId)
            put("gender", snapshot.playerGender.coerceAtLeast(0))
            put("badges_mask", badgesMaskFor(snapshot))
            put("pokedex_caught", snapshot.pokedex?.caught?.size ?: 0)
            put("pokedex_seen", snapshot.pokedex?.seen?.size ?: 0)
            put("play_minutes", snapshot.playMinutes)
            put("money", snapshot.money ?: 0L)
            put("current_location", snapshot.location.mapSecName)
            put("status", if (snapshot.inBattle) "IN_BATTLE" else status)
            put("shinies_caught", shinies)
            put("party", buildJsonArray {
                party.forEach { m ->
                    add(buildJsonObject {
                        put("species", m.species)
                        put("name", m.name)
                        put("level", m.level)
                        put("shiny", m.shiny)
                        put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                    })
                }
            })
            if (newGymClears.isNotEmpty()) {
                put("gym_clears", buildJsonArray {
                    newGymClears.forEach { (badgeIdx, team) ->
                        add(buildJsonObject {
                            put("badge_index", badgeIdx)
                            put("team", buildJsonArray {
                                team.forEach { m ->
                                    add(buildJsonObject {
                                        put("species", m.species)
                                        put("name", m.name)
                                        put("level", m.level)
                                        put("shiny", m.shiny)
                                        put("moves", buildJsonArray { m.moves.forEach { add(JsonPrimitive(it)) } })
                                    })
                                }
                            })
                        })
                    }
                })
            }
        }
        val res = postJson("/api/v1/heartbeat", payload)
        return HubHeartbeatResult(
            inboxCount = res.int("inbox_count"),
            pendingBattles = res.int("pending_battles"),
        )
    }

    suspend fun fetchLobby(playerId: String): HubLobbyState {
        val o = getJson("/api/v1/lobby?player_id=$playerId")
        val players = (o["players"] as? JsonArray)?.mapNotNull { runCatching { parsePlayer(it.jsonObject) }.getOrNull() }.orEmpty()
        val chat = (o["chat"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val m = el.jsonObject
                HubChatMessage(
                    id = m.int("id"),
                    playerId = m.str("player_id"),
                    trainerName = m.str("trainer_name", "Trainer"),
                    badgeCount = m.int("badge_count"),
                    message = m.str("message"),
                    createdAt = m.lng("created_at"),
                )
            }.getOrNull()
        }.orEmpty()
        val challenges = (o["challenges"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val c = el.jsonObject
                HubBattleChallenge(
                    id = c.int("id"),
                    fromId = c.str("from_id"),
                    fromName = c.str("from_name"),
                    fromFc = c.str("from_fc"),
                    toId = c.str("to_id"),
                    toName = c.str("to_name"),
                    toFc = c.str("to_fc"),
                    format = c.str("format", "SINGLES"),
                    levelRule = c.str("level_rule", "LV50"),
                    status = c.str("status", "PENDING"),
                )
            }.getOrNull()
        }.orEmpty()
        return HubLobbyState(players = players, chat = chat, challenges = challenges)
    }

    suspend fun postChat(playerId: String, trainerName: String, message: String): Boolean {
        val res = postJson("/api/v1/chat", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("message", message)
        })
        return res.bool("ok")
    }

    suspend fun fetchLeaderboard(sort: String = "badges", game: String = ""): List<HubPlayer> {
        val gq = if (game.isNotBlank() && game != "all") "&game=$game" else ""
        val o = getJson("/api/v1/leaderboard?sort=$sort&limit=50$gq")
        return (o["entries"] as? JsonArray)?.mapNotNull { runCatching { parsePlayer(it.jsonObject) }.getOrNull() }.orEmpty()
    }

    private fun parseSingleProfile(o: JsonObject): HubPlayerProfile {
        val player = parsePlayer(o["player"]!!.jsonObject)
        val clears = (o["gym_clears"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val c = el.jsonObject
                HubGymClear(
                    badgeIndex = c.int("badge_index"),
                    badgeName = c.str("badge_name"),
                    gymLeader = c.str("gym_leader"),
                    region = c.str("region"),
                    clearedAt = c.lng("cleared_at"),
                    playMinutes = c.int("play_minutes"),
                    team = (c["team"] as? JsonArray)?.mapNotNull { runCatching { parseMon(it.jsonObject) }.getOrNull() }.orEmpty(),
                )
            }.getOrNull()
        }.orEmpty()
        return HubPlayerProfile(player = player, gymClears = clears)
    }

    suspend fun fetchPlayerProfile(playerId: String): HubPlayerProfile? {
        val o = getJson("/api/v1/player/$playerId")
        if (!o.bool("ok")) return null
        val primary = parseSingleProfile(o)
        val linked = (o["linked_trainers"] as? JsonArray)?.mapNotNull { el ->
            runCatching { parseSingleProfile(el.jsonObject) }.getOrNull()
        }.orEmpty().ifEmpty { listOf(primary) }
        return primary.copy(linkedTrainers = linked)
    }

    suspend fun updateTrainerCard(playerId: String, card: HubTrainerCard): HubTrainerCard? {
        val res = postJson("/api/v1/player/card", buildJsonObject {
            put("player_id", playerId)
            put("card", buildJsonObject {
                put("template", card.template)
                put("theme", card.theme)
                put("avatar", card.avatar)
                put("avatar_source", card.avatarSource)
                put("player_sprite_id", card.playerSpriteId)
                put("trainer_class", card.trainerClass)
                put("favorite_type", card.favoriteType)
                put("motto", card.motto)
            })
        })
        if (!res.bool("ok")) return null
        return parseCard(res["card"] as? JsonObject, HubGameId.HGRELOADED)
    }

    suspend fun fetchGts(shinyOnly: Boolean = false): List<HubGtsListing> {
        val q = if (shinyOnly) "?shiny=1" else ""
        val o = getJson("/api/v1/gts$q")
        return (o["listings"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val r = el.jsonObject
                HubGtsListing(
                    id = r.int("id"),
                    sellerId = r.str("seller_id"),
                    sellerName = r.str("seller_name"),
                    sourceGame = r.str("source_game", HubGameId.HGRELOADED),
                    species = r.int("species"),
                    form = r.int("form"),
                    level = r.int("level", 1),
                    shiny = r.bool("shiny"),
                    nickname = r.str("nickname"),
                    abilityName = r.str("ability_name"),
                    natureName = r.str("nature_name"),
                    moves = (r["moves"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty(),
                    wantSpecies = r.int("want_species"),
                    wantMinLevel = r.int("want_min_level", 1),
                    wantMaxLevel = r.int("want_max_level", 100),
                    note = r.str("note"),
                )
            }.getOrNull()
        }.orEmpty()
    }

    suspend fun fetchInbox(playerId: String): List<HubInboxItem> {
        val o = getJson("/api/v1/gts/inbox?player_id=$playerId")
        return (o["items"] as? JsonArray)?.mapNotNull { el ->
            runCatching {
                val r = el.jsonObject
                HubInboxItem(
                    id = r.int("id"),
                    source = r.str("source", "GTS"),
                    sourceGame = r.str("source_game", HubGameId.HGRELOADED),
                    fromName = r.str("from_name"),
                    species = r.int("species"),
                    level = r.int("level", 1),
                    shiny = r.bool("shiny"),
                    nickname = r.str("nickname"),
                )
            }.getOrNull()
        }.orEmpty()
    }

    suspend fun battleChallenge(fromId: String, toId: String, format: String = "SINGLES", levelRule: String = "LV50"): Boolean {
        val res = postJson("/api/v1/battle/challenge", buildJsonObject {
            put("from_id", fromId)
            put("to_id", toId)
            put("format", format)
            put("level_rule", levelRule)
        })
        return res.bool("ok")
    }

    suspend fun battleRespond(challengeId: Int, playerId: String, accept: Boolean): Boolean {
        val res = postJson("/api/v1/battle/respond", buildJsonObject {
            put("challenge_id", challengeId)
            put("player_id", playerId)
            put("accept", accept)
        })
        return res.bool("ok")
    }

    suspend fun battleReport(challengeId: Int, winnerId: String): Boolean {
        val res = postJson("/api/v1/battle/report", buildJsonObject {
            put("challenge_id", challengeId)
            put("winner_id", winnerId)
        })
        return res.bool("ok")
    }

    private fun parseBattleSession(o: JsonObject): HubBattleSession? {
        if (!o.bool("ok")) return null
        val oppParty = (o["opponent_party_pk4"] as? JsonArray)?.mapNotNull { el ->
            decodePk4((el as? JsonPrimitive)?.content)
        }.orEmpty()
        val turnObj = o["turn"] as? JsonObject
        return HubBattleSession(
            challengeId = o.int("challenge_id"),
            status = o.str("status"),
            isHost = o.bool("is_host"),
            hostId = o.str("host_id"),
            guestId = o.str("guest_id"),
            format = o.str("format", "SINGLES"),
            levelRule = o.str("level_rule", "LV50"),
            baseSeed = o.lng("base_seed") and 0xFFFFFFFFL,
            hostReady = o.bool("host_ready"),
            guestReady = o.bool("guest_ready"),
            opponentName = o.str("opponent_name", "Rival"),
            oppPartyPk4 = oppParty,
            winnerId = o.str("winner_id").ifEmpty { null },
            turnReady = turnObj?.bool("both_ready") ?: false,
            turnSeed = (turnObj?.lng("turn_seed") ?: 0L) and 0xFFFFFFFFL,
            remoteActionHex = turnObj?.str("remote_action").orEmpty(),
        )
    }

    suspend fun battleSessionReady(
        challengeId: Int,
        playerId: String,
        trainerName: String,
        partyPk4: List<ByteArray>,
    ): HubBattleSession? {
        val res = postJson("/api/v1/battle/session/ready", buildJsonObject {
            put("challenge_id", challengeId)
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("party_pk4", buildJsonArray {
                partyPk4.take(6).forEach { add(JsonPrimitive(encodePk4(it))) }
            })
        })
        return parseBattleSession(res)
    }

    suspend fun battleSessionPoll(
        challengeId: Int,
        playerId: String,
        turn: Int? = null,
        subTurn: Int? = null,
    ): HubBattleSession? {
        val q = buildString {
            append("?player_id=").append(playerId)
            if (turn != null && subTurn != null) {
                append("&turn=").append(turn).append("&sub_turn=").append(subTurn)
            }
        }
        val res = getJson("/api/v1/battle/session/$challengeId$q")
        return parseBattleSession(res)
    }

    suspend fun battleSessionAction(
        challengeId: Int,
        playerId: String,
        turn: Int,
        subTurn: Int,
        actionHex: String,
    ): HubBattleTurnResult {
        val res = postJson("/api/v1/battle/session/$challengeId/action", buildJsonObject {
            put("player_id", playerId)
            put("turn", turn)
            put("sub_turn", subTurn)
            put("action_hex", actionHex)
        })
        return HubBattleTurnResult(
            ok = res.bool("ok"),
            status = res.str("status"),
            bothReady = res.bool("both_ready"),
            remoteActionHex = res.str("remote_action"),
            turnSeed = res.lng("turn_seed") and 0xFFFFFFFFL,
        )
    }

    suspend fun battleSessionFinish(challengeId: Int, playerId: String, winnerId: String): Boolean {
        val res = postJson("/api/v1/battle/session/$challengeId/finish", buildJsonObject {
            put("player_id", playerId)
            put("winner_id", winnerId)
        })
        return res.bool("ok")
    }

    suspend fun battleSessionCancel(challengeId: Int, playerId: String): Boolean {
        val res = postJson("/api/v1/battle/session/$challengeId/cancel", buildJsonObject {
            put("player_id", playerId)
        })
        return res.bool("ok")
    }

    suspend fun tradeCreate(playerId: String, trainerName: String): String? {
        val res = postJson("/api/v1/trade/create", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
        })
        return if (res.bool("ok")) res.str("code").ifEmpty { null } else null
    }

    suspend fun tradeJoin(code: String, playerId: String, trainerName: String): HubTradeRoom? {
        val res = postJson("/api/v1/trade/join", buildJsonObject {
            put("code", code.trim().uppercase())
            put("player_id", playerId)
            put("trainer_name", trainerName)
        })
        return parseTradeRoom(res)
    }

    suspend fun tradeState(code: String, playerId: String): HubTradeRoom? {
        val res = getJson("/api/v1/trade/${code.trim().uppercase()}?player_id=$playerId")
        return parseTradeRoom(res)
    }

    suspend fun tradeCancel(code: String, playerId: String): Boolean {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/cancel", buildJsonObject {
            put("player_id", playerId)
        })
        return res.bool("ok")
    }

    fun encodePk4(bytes: ByteArray): String = bytes.toByteString().base64()
    fun decodePk4(b64: String?): ByteArray? = b64?.takeIf { it.isNotBlank() }?.decodeBase64()?.toByteArray()

    suspend fun gtsDeposit(
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        wantSpecies: Int = 0,
        note: String = "",
        sourceGame: String = HubGameId.HGRELOADED,
    ): Boolean {
        val res = postJson("/api/v1/gts/deposit", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("held_item", mon.heldItem)
            put("pk4_b64", encodePk4(pk4))
            put("want_species", wantSpecies)
            put("want_min_level", 1)
            put("want_max_level", 100)
            put("note", note)
        })
        return res.bool("ok")
    }

    suspend fun gtsTrade(
        listingId: Int,
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubGtsTradeResult {
        val res = postJson("/api/v1/gts/trade", buildJsonObject {
            put("listing_id", listingId)
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("pk4_b64", encodePk4(pk4))
        })
        return HubGtsTradeResult(
            ok = res.bool("ok"),
            receivedPk4 = decodePk4(res.str("received_pk4_b64")),
            sourceGame = res.str("source_game", HubGameId.HGRELOADED),
            species = res.int("species"),
            fromName = res.str("from_name"),
            error = res.str("error").ifEmpty { null },
        )
    }

    suspend fun gtsCancel(listingId: Int, playerId: String): HubClaimResult? {
        val res = postJson("/api/v1/gts/cancel", buildJsonObject {
            put("listing_id", listingId)
            put("player_id", playerId)
        })
        val raw = if (res.bool("ok")) decodePk4(res.str("returned_pk4_b64")) else null
        return raw?.let { HubClaimResult(it, res.str("source_game", HubGameId.HGRELOADED)) }
    }

    suspend fun claimInbox(inboxId: Int, playerId: String): HubClaimResult? {
        val res = postJson("/api/v1/gts/claim", buildJsonObject {
            put("inbox_id", inboxId)
            put("player_id", playerId)
        })
        val raw = if (res.bool("ok")) decodePk4(res.str("pk4_b64")) else null
        return raw?.let { HubClaimResult(it, res.str("source_game", HubGameId.HGRELOADED)) }
    }

    suspend fun wonderSubmit(
        playerId: String,
        trainerName: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubWonderResult {
        val res = postJson("/api/v1/wonder/submit", buildJsonObject {
            put("player_id", playerId)
            put("trainer_name", trainerName)
            put("source_game", sourceGame)
            put("species", mon.species)
            put("form", mon.form)
            put("level", mon.level)
            put("shiny", mon.shiny)
            put("nickname", mon.nickname)
            put("pk4_b64", encodePk4(pk4))
        })
        return HubWonderResult(
            ok = res.bool("ok"),
            matched = res.bool("matched"),
            receivedPk4 = decodePk4(res.str("received_pk4_b64")),
            sourceGame = res.str("source_game", HubGameId.HGRELOADED),
            species = res.int("species"),
            level = res.int("level", 1),
            fromName = res.str("from_name"),
        )
    }

    suspend fun tradeOffer(
        code: String,
        playerId: String,
        mon: Gen4PcSlot,
        pk4: ByteArray,
        sourceGame: String = HubGameId.HGRELOADED,
    ): HubTradeRoom? {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/offer", buildJsonObject {
            put("player_id", playerId)
            put("source_game", sourceGame)
            put("pk4_b64", encodePk4(pk4))
            put("offer", buildJsonObject {
                put("species", mon.species)
                put("name", mon.nickname.ifBlank { speciesName(mon.species) })
                put("level", mon.level)
                put("shiny", mon.shiny)
            })
        })
        return parseTradeRoom(res)
    }

    suspend fun tradeConfirm(code: String, playerId: String): HubTradeRoom? {
        val res = postJson("/api/v1/trade/${code.trim().uppercase()}/confirm", buildJsonObject {
            put("player_id", playerId)
        })
        return parseTradeRoom(res)
    }

    private fun parseTradeRoom(res: JsonObject): HubTradeRoom? {
        if (!res.bool("ok")) return null
        val r = res["room"] as? JsonObject ?: return null
        return HubTradeRoom(
            code = r.str("code"),
            status = r.str("status"),
            hostId = r.str("host_id"),
            hostName = r.str("host_name"),
            guestId = r.str("guest_id").ifEmpty { null },
            guestName = r.str("guest_name").ifEmpty { null },
            hostOffer = (r["host_offer"] as? JsonObject)?.let(::parseMon),
            guestOffer = (r["guest_offer"] as? JsonObject)?.let(::parseMon),
            hostConfirmed = r.bool("host_confirmed"),
            guestConfirmed = r.bool("guest_confirmed"),
            receivedPk4B64 = r.str("received_pk4_b64").ifEmpty { null },
            receivedSourceGame = r.str("received_source_game").ifEmpty { null },
        )
    }
}
