package com.danidipp.sneakygrounditems.integration

import org.bukkit.Bukkit
import org.bukkit.entity.Player

/** Tells SneakySkills (its CardsApi) who took somebody else's placed item, for the Duel Disk bonus Itchy and Sorry. */
object CardMoves {
    /** [creator]: the name of whoever put it down; nothing happens while they are away. */
    fun stolen(thief: Player, creator: String?) {
        val owner = creator?.let(Bukkit::getPlayerExact)?.takeIf { it != thief } ?: return
        val plugin = Bukkit.getPluginManager().getPlugin("SneakySkills")?.takeIf { it.isEnabled } ?: return
        try {
            Class.forName("com.sneakyskills.api.CardsApi", true, plugin.javaClass.classLoader)
                .getMethod("stolen", Player::class.java, Player::class.java).invoke(null, thief, owner)
        } catch (_: ReflectiveOperationException) {
        } catch (_: LinkageError) {
        }
    }
}
