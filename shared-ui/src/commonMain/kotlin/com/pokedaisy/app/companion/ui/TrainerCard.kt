package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.HubPlayer
import com.pokedaisy.app.companion.HubTrainerCard
import com.pokedaisy.app.companion.badgeDefsForGame
import com.pokedaisy.app.companion.data.HubGameId
import com.pokedaisy.app.companion.ui.theme.pixelFontFamily

/**
 * PokeCharms-inspired visual Trainer Card & Live Card Editor for the PokeFlower Online Hub.
 * Renders real verified party sprites (via [SpeciesPicture]), real earned badges (Johto+Kanto or Unova+Johto),
 * milestone stars, custom themes/templates/avatars/classes/types/mottos, and syncs live to the Oracle Hub.
 */
data class CardThemePalette(
    val id: String,
    val label: String,
    val bgTop: Color,
    val bgBottom: Color,
    val border: Color,
    val accent: Color,
    val slotBg: Color,
)

val CARD_TEMPLATES = listOf(
    "CLASSIC_HGSS" to "HGSS",
    "MODERN_BW2" to "BW2",
    "HOLO_CHAMPION" to "HOLO",
    "RETRO_PIXEL" to "RETRO",
)

val CARD_THEMES = listOf(
    CardThemePalette("HEARTGOLD", "GOLD", Color(0xFF4A2028), Color(0xFF21121B), Color(0xFFF2C14E), Color(0xFFFFDE7D), Color(0x55180A12)),
    CardThemePalette("BOUNDLESS", "UNOVA", Color(0xFF23284A), Color(0xFF121428), Color(0xFF7B9CFF), Color(0xFFA8C5FF), Color(0x550C0F22)),
    CardThemePalette("FIRE", "FIRE", Color(0xFF6B2218), Color(0xFF2B0E0C), Color(0xFFFF7A45), Color(0xFFFFB26B), Color(0x55220806)),
    CardThemePalette("WATER", "WATER", Color(0xFF143C66), Color(0xFF0A1D36), Color(0xFF4CC3FF), Color(0xFF9BE4FF), Color(0x55061529)),
    CardThemePalette("GRASS", "GRASS", Color(0xFF194B2B), Color(0xFF0D2617), Color(0xFF5AD46E), Color(0xFFA6F29B), Color(0x55071B0E)),
    CardThemePalette("ELECTRIC", "VOLT", Color(0xFF574512), Color(0xFF241C08), Color(0xFFFFD83D), Color(0xFFFFEE88), Color(0x551D1604)),
    CardThemePalette("PSYCHIC", "PSY", Color(0xFF5A1E47), Color(0xFF260C22), Color(0xFFFF6EB4), Color(0xFFFFB3D9), Color(0x551C0717)),
    CardThemePalette("DRAGON", "DRGN", Color(0xFF2E1E66), Color(0xFF150E36), Color(0xFF9E7BFF), Color(0xFFCBB6FF), Color(0x550E0926)),
    CardThemePalette("GHOST", "GHOST", Color(0xFF2E2242), Color(0xFF140E21), Color(0xFFB388FF), Color(0xFFD6BBFF), Color(0x550D0817)),
    CardThemePalette("FAIRY", "FAIRY", Color(0xFF5E2B44), Color(0xFF2A1220), Color(0xFFFF9AD2), Color(0xFFFFCBE8), Color(0x551E0B15)),
    CardThemePalette("DARK", "DARK", Color(0xFF24242A), Color(0xFF101014), Color(0xFFB8B8C8), Color(0xFFE0E0F0), Color(0x5508080A)),
    CardThemePalette("STARLIGHT", "STAR", Color(0xFF1B1F42), Color(0xFF2D1638), Color(0xFFF8D06B), Color(0xFFFFEAB0), Color(0x55100D24)),
)

val CARD_AVATARS = listOf(
    "POKEFLOWER" to "FLOWER",
    "GOLD" to "ETHAN",
    "LYRA" to "LYRA",
    "RED" to "RED",
    "NATE" to "NATE",
    "ROSA" to "ROSA",
    "N" to "N",
    "LANCE" to "LANCE",
    "CYNTHIA" to "CYNTHIA",
)

val CARD_TRAINER_CLASSES = listOf(
    "Ace Trainer",
    "Champion",
    "Dragon Tamer",
    "Shiny Hunter",
    "Gym Challenger",
    "Battle Master",
    "Hex Maniac",
    "Rocket Slayer",
    "Collector",
    "Legend Seeker",
)

val CARD_TYPES = listOf(
    "FIRE" to Color(0xFFE85D3B),
    "WATER" to Color(0xFF3E92E8),
    "GRASS" to Color(0xFF4DB852),
    "ELECTRIC" to Color(0xFFE8BF28),
    "PSYCHIC" to Color(0xFFE8588E),
    "ICE" to Color(0xFF5EC4D6),
    "DRAGON" to Color(0xFF6B5CE8),
    "DARK" to Color(0xFF5A4E5E),
    "FAIRY" to Color(0xFFE888C2),
    "FIGHTING" to Color(0xFFC84638),
    "GHOST" to Color(0xFF6E589E),
    "STEEL" to Color(0xFF8C9AB0),
    "GROUND" to Color(0xFFC8964A),
    "ROCK" to Color(0xFFA8924C),
    "FLYING" to Color(0xFF7FA8E8),
    "BUG" to Color(0xFF8CB838),
    "POISON" to Color(0xFF9C4EB8),
    "NORMAL" to Color(0xFF9E9C8E),
)

private fun themePaletteOf(id: String): CardThemePalette =
    CARD_THEMES.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: CARD_THEMES.first()

private fun typeColorOf(type: String): Color =
    CARD_TYPES.firstOrNull { it.first.equals(type, ignoreCase = true) }?.second ?: Color(0xFFE85D3B)

private fun trainerCardStars(p: HubPlayer): Int {
    var stars = 0
    if (p.badgeCount >= 4) stars++
    if (p.badgeCount >= 8) stars++
    if (p.badgeCount >= 16) stars++
    if (p.battleWins >= 5 || p.tradesCompleted >= 5) stars++
    if (p.pokedexCaught >= 100 || p.shiniesCaught >= 1) stars++
    return stars.coerceIn(0, 5)
}

/**
 * Optional provider for in-game / ROM-extracted player sprites (Tier 2 & future HgReloaded / Boundless Black 2
 * player sprite selectors). When non-null and returning a bitmap for `(gameId, spriteId)`, [TrainerAvatarBadge]
 * renders that live player sprite automatically whenever `card.avatarSource == "AUTO"` and `spriteId >= 0`.
 */
interface TrainerSpriteProvider {
    @Composable
    fun bitmap(gameId: String, spriteId: Int): ImageBitmap?
}

val LocalTrainerSpriteProvider = compositionLocalOf<TrainerSpriteProvider?> { null }

@Composable
fun TrainerAvatarBadge(
    avatarId: String,
    accent: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    gameId: String = HubGameId.HGRELOADED,
    playerSpriteId: Int = -1,
    avatarSource: String = "AUTO",
) {
    val id = avatarId.uppercase()
    val spriteProvider = LocalTrainerSpriteProvider.current
    val customSprite = if (avatarSource.equals("AUTO", ignoreCase = true) && playerSpriteId >= 0 && spriteProvider != null) {
        spriteProvider.bitmap(gameId, playerSpriteId)
    } else null
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(0xFF1A1522))
            .border(2.dp, accent, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (customSprite != null) {
            Image(
                bitmap = customSprite,
                contentDescription = null,
                modifier = Modifier.size(size * 0.84f),
                filterQuality = FilterQuality.None,
            )
        } else if (id == "POKEFLOWER") {
            Canvas(Modifier.size(size * 0.78f)) { drawModernLogo() }
        } else {
            val (capMain, capTrim, skin, hair) = when (id) {
                "GOLD" -> listOf(Color(0xFFF0C83C), Color(0xFF202028), Color(0xFFFFD8B8), Color(0xFF24242E))
                "LYRA" -> listOf(Color(0xFFF6F4EE), Color(0xFFE03E38), Color(0xFFFFD8B8), Color(0xFF7B4A2E))
                "RED" -> listOf(Color(0xFFE23632), Color(0xFFFFFFFF), Color(0xFFFFD8B8), Color(0xFF1E1E24))
                "NATE" -> listOf(Color(0xFF3474E0), Color(0xFFE8423B), Color(0xFFFFD8B8), Color(0xFF4C3326))
                "ROSA" -> listOf(Color(0xFFFF6894), Color(0xFFFFFFFF), Color(0xFFFFD8B8), Color(0xFF5A3828))
                "N" -> listOf(Color(0xFF222228), Color(0xFFF5F5F5), Color(0xFFFFE0C4), Color(0xFF52C46C))
                "LANCE" -> listOf(Color(0xFFD83434), Color(0xFFF2C14E), Color(0xFFFFD8B8), Color(0xFFE04838))
                "CYNTHIA" -> listOf(Color(0xFF201E28), Color(0xFFF5C842), Color(0xFFFFDFC4), Color(0xFFF4DC78))
                else -> listOf(Color(0xFFE8423B), Color(0xFFF5C842), Color(0xFFFFD8B8), Color(0xFF2A2634))
            }
            Canvas(Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                // Shoulders / jacket
                drawOval(capMain, Offset(w * 0.14f, h * 0.68f), Size(w * 0.72f, h * 0.45f))
                drawOval(capTrim, Offset(w * 0.34f, h * 0.72f), Size(w * 0.32f, h * 0.30f))
                // Hair backdrop
                drawCircle(hair, w * 0.28f, Offset(w * 0.50f, h * 0.46f))
                // Face
                drawCircle(skin, w * 0.21f, Offset(w * 0.50f, h * 0.50f))
                // Eyes
                drawCircle(Color(0xFF1E1A24), w * 0.032f, Offset(w * 0.43f, h * 0.51f))
                drawCircle(Color(0xFF1E1A24), w * 0.032f, Offset(w * 0.57f, h * 0.51f))
                // Signature cap / crown / headpiece
                drawOval(capMain, Offset(w * 0.22f, h * 0.17f), Size(w * 0.56f, h * 0.26f))
                drawRect(capTrim, Offset(w * 0.24f, h * 0.33f), Size(w * 0.52f, h * 0.065f))
            }
        }
    }
}

/** Full PokeCharms-style Trainer Card rendering verified live stats, sprites, and badges. */
@Composable
fun PokeCharmsTrainerCard(
    player: HubPlayer,
    card: HubTrainerCard = player.card,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    val pal = themePaletteOf(card.theme)
    val badgeDefs = remember(player.gameId) { badgeDefsForGame(player.gameId) }
    val stars = remember(player) { trainerCardStars(player) }
    val typeCol = typeColorOf(card.favoriteType)
    val isHolo = card.template.equals("HOLO_CHAMPION", ignoreCase = true)
    val isRetro = card.template.equals("RETRO_PIXEL", ignoreCase = true)
    val isModern = card.template.equals("MODERN_BW2", ignoreCase = true)
    val cornerRadius = if (isRetro) u * 2 else u * 6
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = when {
        isHolo -> Color(0xFFFFE07A)
        isModern -> pal.border
        isRetro -> Color(0xFFE8E2D0)
        else -> pal.border
    }

    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(pal.bgTop, pal.bgBottom)))
            .border(if (isHolo) 2.5.dp else 2.dp, borderColor, shape),
    ) {
        // Decorative card canvas backdrop (Poké Ball watermark, holo bands, or subtle grid)
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            // Translucent Poké Ball watermark on right side
            val wmR = minOf(w, h) * 0.36f
            val wmC = Offset(w - wmR * 0.65f, h * 0.42f)
            drawCircle(Color.White.copy(alpha = 0.06f), wmR, wmC, style = Stroke(wmR * 0.14f))
            drawLine(
                Color.White.copy(alpha = 0.06f),
                Offset(wmC.x - wmR, wmC.y),
                Offset(wmC.x + wmR, wmC.y),
                strokeWidth = wmR * 0.12f,
            )
            drawCircle(Color.White.copy(alpha = 0.07f), wmR * 0.28f, wmC, style = Stroke(wmR * 0.10f))

            if (isHolo) {
                // Prismatic diagonal sheen bands
                drawLine(Color(0x28FFE88C), Offset(w * 0.05f, 0f), Offset(w * 0.35f, h), strokeWidth = w * 0.08f)
                drawLine(Color(0x2288F4FF), Offset(w * 0.48f, 0f), Offset(w * 0.78f, h), strokeWidth = w * 0.06f)
                drawLine(Color(0x1EFF98E0), Offset(w * 0.72f, 0f), Offset(w * 1.02f, h), strokeWidth = w * 0.05f)
            } else if (isModern) {
                // Sleek Unova header accent bar
                drawRect(pal.accent.copy(alpha = 0.12f), Offset(0f, 0f), Size(w, h * 0.22f))
            }
        }

        Column(
            Modifier.fillMaxWidth().padding(u * 5),
            verticalArrangement = Arrangement.spacedBy(u * 3),
        ) {
            // Top Identity Row: Avatar + Name/ID/Class + Game/Type Pills & Stars
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TrainerAvatarBadge(
                    avatarId = card.avatar,
                    accent = pal.accent,
                    size = u * 26,
                    gameId = player.gameId,
                    playerSpriteId = card.playerSpriteId,
                    avatarSource = card.avatarSource,
                )
                Spacer(Modifier.width(u * 4))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(u * 1)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        GbaText(
                            player.trainerName.uppercase(),
                            Color.White,
                            Color(0xAA000000),
                            m,
                            maxLines = 1,
                        )
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(u * 2))
                                .background(pal.accent.copy(alpha = 0.24f))
                                .border(1.dp, pal.accent, RoundedCornerShape(u * 2))
                                .padding(horizontal = u * 2, vertical = u * 0.5f),
                        ) {
                            GbaText(HubGameId.shortTag(player.gameId), pal.accent, Color(0xAA000000), small, maxLines = 1)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        GbaText(
                            "${card.trainerClass} · ID ${player.trainerId.toString().padStart(5, '0')}",
                            Color(0xFFE0DCE8),
                            Color(0xAA000000),
                            small,
                            maxLines = 1,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(u * 2))
                                .background(typeCol)
                                .padding(horizontal = u * 3, vertical = u * 0.5f),
                        ) {
                            GbaText(card.favoriteType.uppercase(), Color.White, Color(0x99000000), small, maxLines = 1)
                        }
                        if (stars > 0) {
                            GbaText(
                                "★".repeat(stars),
                                Color(0xFFFFDF5C),
                                Color(0xAA000000),
                                small,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Custom Bio / Motto Quote
            if (card.motto.isNotBlank()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(pal.slotBg)
                        .padding(horizontal = u * 3, vertical = u * 2),
                ) {
                    GbaText("\"${card.motto}\"", Color(0xFFF6F2FC), Color(0xAA000000), small, maxLines = 2)
                }
            }

            // Compact Verified Stats Strip
            val hours = player.playMinutes / 60
            val mins = player.playMinutes % 60
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(u * 2))
                    .background(pal.slotBg)
                    .padding(horizontal = u * 3, vertical = u * 2),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GbaText("${player.battleWins}W-${player.battleLosses}L", pal.accent, Color(0xAA000000), small, maxLines = 1)
                GbaText("DEX ${player.pokedexCaught}", Color(0xFFEAE6F2), Color(0xAA000000), small, maxLines = 1)
                GbaText("TRADES ${player.tradesCompleted}", Color(0xFFEAE6F2), Color(0xAA000000), small, maxLines = 1)
                GbaText("${hours}h${mins}m", Color(0xFFEAE6F2), Color(0xAA000000), small, maxLines = 1)
            }

            // 6-Slot Pokémon Team Grid (2 rows x 3 columns)
            val slots = List(6) { idx -> player.party.getOrNull(idx) }
            Column(verticalArrangement = Arrangement.spacedBy(u * 2)) {
                slots.chunked(3).forEach { rowMons ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        rowMons.forEach { mon ->
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(u * 3))
                                    .background(pal.slotBg)
                                    .border(
                                        1.dp,
                                        if (mon?.shiny == true) Color(0xFFFFD84D) else pal.border.copy(alpha = 0.45f),
                                        RoundedCornerShape(u * 3),
                                    )
                                    .padding(vertical = u * 2, horizontal = u * 2),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (mon == null) {
                                    GbaText("—", Color(0x66FFFFFF), Color.Transparent, small)
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        val iconAsset = if (mon.shiny) "icons/shiny/${mon.species}.png" else "icons/${mon.species}.png"
                                        SpeciesPicture(
                                            species = mon.species,
                                            asset = iconAsset,
                                            size = u * 20,
                                            fit = true,
                                            shiny = mon.shiny,
                                        )
                                        GbaText(
                                            "${if (mon.shiny) "★" else ""}${mon.name}",
                                            if (mon.shiny) Color(0xFFFFE57F) else Color.White,
                                            Color(0xAA000000),
                                            small,
                                            maxLines = 1,
                                        )
                                        GbaText("Lv.${mon.level}", pal.accent, Color(0xAA000000), small, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Verified 16-Badge Case Strip (2 rows of 8)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(u * 2))
                    .background(pal.slotBg)
                    .padding(u * 2),
                verticalArrangement = Arrangement.spacedBy(u * 1.5f),
            ) {
                GbaText(
                    "BADGES ${player.badgeCount}/${badgeDefs.size} · ${HubGameId.label(player.gameId)}",
                    pal.accent,
                    Color(0xAA000000),
                    small,
                    maxLines = 1,
                )
                badgeDefs.chunked(8).forEach { rowBadges ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 1.5f)) {
                        rowBadges.forEach { b ->
                            val earned = ((player.badgesMask shr b.index) and 1) == 1
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(u * 1.5f))
                                    .background(if (earned) pal.accent.copy(alpha = 0.28f) else Color(0x22FFFFFF))
                                    .border(
                                        1.dp,
                                        if (earned) pal.accent else Color(0x28FFFFFF),
                                        RoundedCornerShape(u * 1.5f),
                                    )
                                    .padding(vertical = u * 1.5f),
                                contentAlignment = Alignment.Center,
                            ) {
                                GbaText(
                                    if (earned) "★" else b.name.take(1),
                                    if (earned) Color(0xFFFFE67A) else Color(0x55FFFFFF),
                                    Color(0x88000000),
                                    small,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Interactive PokeCharms-style Live Trainer Card Editor with instant preview and Oracle Hub sync. */
@Composable
fun TrainerCardEditor(
    player: HubPlayer,
    saving: Boolean,
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onCancel: () -> Unit,
    onSave: (HubTrainerCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = m.u
    var draft by remember(player.playerId, player.card) { mutableStateOf(player.card) }

    Column(modifier.fillMaxSize()) {
        OptionTitleWindow(
            title = "TRAINER CARD STUDIO",
            m = m,
            trailing = HubGameId.shortTag(player.gameId),
        )
        Spacer(Modifier.height(u * 3))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 3)) {
            OptionButton("BACK", small, onClick = onCancel)
            OptionButton(
                label = if (saving) "SAVING..." else "SAVE CARD",
                m = small,
                emphasis = true,
                enabled = !saving,
                modifier = Modifier.weight(1f),
                onClick = { onSave(draft) },
            )
        }
        Spacer(Modifier.height(u * 3))

        OptionListWindow(m, Modifier.fillMaxWidth().weight(1f)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(u * 4),
                verticalArrangement = Arrangement.spacedBy(u * 4),
            ) {
                // Live Card Preview
                PokeCharmsTrainerCard(player = player, card = draft, m = m, small = small)

                // Template Picker
                GbaText("CARD TEMPLATE", OptionColors.value, OptionColors.valueShadow, small)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                    CARD_TEMPLATES.forEach { (id, label) ->
                        OptionButton(
                            label = label,
                            m = small,
                            emphasis = draft.template.equals(id, ignoreCase = true),
                            modifier = Modifier.weight(1f),
                            onClick = { draft = draft.copy(template = id) },
                        )
                    }
                }

                // Theme / Background Picker (3 rows of 4)
                GbaText("CARD THEME & BACKGROUND", OptionColors.value, OptionColors.valueShadow, small)
                CARD_THEMES.chunked(4).forEach { rowThemes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        rowThemes.forEach { t ->
                            val selected = draft.theme.equals(t.id, ignoreCase = true)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(u * 2))
                                    .background(Brush.verticalGradient(listOf(t.bgTop, t.bgBottom)))
                                    .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else t.border, RoundedCornerShape(u * 2))
                                    .soundClickable { draft = draft.copy(theme = t.id) }
                                    .padding(vertical = u * 2.5f),
                                contentAlignment = Alignment.Center,
                            ) {
                                GbaText(
                                    if (selected) "★ ${t.label}" else t.label,
                                    if (selected) Color.White else t.accent,
                                    Color(0xAA000000),
                                    small,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Avatar Picker (3 rows of 3)
                GbaText("TRAINER AVATAR", OptionColors.value, OptionColors.valueShadow, small)
                CARD_AVATARS.chunked(3).forEach { rowAv ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        rowAv.forEach { (id, label) ->
                            OptionButton(
                                label = label,
                                m = small,
                                emphasis = draft.avatar.equals(id, ignoreCase = true),
                                modifier = Modifier.weight(1f),
                                onClick = { draft = draft.copy(avatar = id) },
                            )
                        }
                    }
                }

                // Trainer Class Picker (2 rows of 5 -> 5 rows of 2 for readability)
                GbaText("TRAINER CLASS", OptionColors.value, OptionColors.valueShadow, small)
                CARD_TRAINER_CLASSES.chunked(2).forEach { rowCls ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        rowCls.forEach { cls ->
                            OptionButton(
                                label = cls,
                                m = small,
                                emphasis = draft.trainerClass.equals(cls, ignoreCase = true),
                                modifier = Modifier.weight(1f),
                                onClick = { draft = draft.copy(trainerClass = cls) },
                            )
                        }
                    }
                }

                // Favorite Type Picker (3 rows of 6 -> 6 rows of 3)
                GbaText("FAVORITE TYPE", OptionColors.value, OptionColors.valueShadow, small)
                CARD_TYPES.chunked(3).forEach { rowTypes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(u * 2)) {
                        rowTypes.forEach { (tName, tCol) ->
                            val selected = draft.favoriteType.equals(tName, ignoreCase = true)
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(u * 2))
                                    .background(if (selected) tCol else tCol.copy(alpha = 0.35f))
                                    .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else tCol, RoundedCornerShape(u * 2))
                                    .soundClickable { draft = draft.copy(favoriteType = tName) }
                                    .padding(vertical = u * 2),
                                contentAlignment = Alignment.Center,
                            ) {
                                GbaText(tName, Color.White, Color(0x99000000), small, maxLines = 1)
                            }
                        }
                    }
                }

                // Custom Motto
                GbaText("TRAINER MOTTO (MAX 48 CHARS)", OptionColors.value, OptionColors.valueShadow, small)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(u * 2))
                        .background(OptionColors.imageWell)
                        .border(1.dp, OptionColors.divider, RoundedCornerShape(u * 2))
                        .padding(horizontal = u * 3, vertical = u * 3),
                ) {
                    BasicTextField(
                        value = draft.motto,
                        onValueChange = { draft = draft.copy(motto = it.replace("\n", " ").take(48)) },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = OptionColors.label,
                            fontFamily = pixelFontFamily(),
                        ),
                        cursorBrush = SolidColor(OptionColors.value),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (draft.motto.isEmpty()) {
                                GbaText("Type your trainer motto...", OptionColors.muted, OptionColors.mutedShadow, small)
                            }
                            inner()
                        },
                    )
                }
            }
        }
    }
}
