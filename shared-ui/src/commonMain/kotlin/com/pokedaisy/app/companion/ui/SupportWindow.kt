package com.pokedaisy.app.companion.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pokedaisy.app.companion.SupportAsk
import com.pokedaisy.app.companion.i18n.tr
import com.pokedaisy.app.companion.ui.theme.gbaFocusRing

/**
 * The support window ([SupportAsk]): the flower in the title, a gold frame round the rest, a red heart and a thank you
 * (no hours: a count read as being watched, the user's call), a few lines on why it helps, then a big tile per site - its
 * own mark in its own colours over its name - and REMIND ME LATER (where the D-pad starts) beside NO THANKS. Tiles sit side by side, or one under another in
 * a narrow window (a phone held upright). Outside the window (BACK, a tap on the dim) is a REMIND ME LATER.
 */
@Composable
fun SupportWindow(
    m: GbaTextMetrics,
    small: GbaTextMetrics,
    onSite: (SupportAsk.Site) -> Unit,
    onLater: () -> Unit,
    onNoThanks: () -> Unit,
    onSupporter: () -> Unit = {},
) {
    // Donation/tip prompts are removed in PokeFlower.
}
