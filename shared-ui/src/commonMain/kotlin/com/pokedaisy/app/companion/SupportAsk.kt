package com.pokedaisy.app.companion

/**
 * The one ask for support: after [FIRST_ASK] of play (a game running, not paused or asleep), the Library shows the support
 * window ([com.pokedaisy.app.companion.ui.SupportWindow]) once. REMIND ME LATER asks again [REMIND_AFTER] of play later;
 * NO THANKS or a site picked ends it.
 */
object SupportAsk {
    const val HOUR = 60 * 60 * 1000L
    const val FIRST_ASK = 5 * HOUR
    const val REMIND_AFTER = 5 * HOUR

    enum class Site(val label: String, val url: String, val shortLabel: String = label)

    /** Disabled in PokeFlower (no donation/tip prompts). */
    fun due(played: Long, askAt: Long, done: Boolean): Boolean = false

    fun remindAt(played: Long): Long = played + REMIND_AFTER
}
