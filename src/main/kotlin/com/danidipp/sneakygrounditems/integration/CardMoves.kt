package com.danidipp.sneakygrounditems.integration

import com.sneakyskills.api.CardsApi
import org.bukkit.Bukkit
import org.bukkit.entity.Player

/** Tells SneakySkills (its CardsApi) who took somebody else's placed item, for the Duel Disk bonus Itchy and Sorry. */
object CardMoves {
    /**
     * [creator]: the name of whoever put it down; nothing happens while they are away. Never throws: the item is off
     * the ground and not with the thief yet when this is called, so a failure in SneakySkills must not stop that.
     */
    fun stolen(thief: Player, creator: String?) {
        val owner = creator?.let(Bukkit::getPlayerExact)?.takeIf { it != thief } ?: return
        if (!Bukkit.getPluginManager().isPluginEnabled("SneakySkills")) return
        try {
            CardsApi.stolen(thief, owner)
        } catch (_: Throwable) {
        }
    }
}
