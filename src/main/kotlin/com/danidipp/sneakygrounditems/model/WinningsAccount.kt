package com.danidipp.sneakygrounditems.model

/**
 * A winnings account a Banker Price Gun sale is priced in (SneakyEconomy, statements 99 and 101): a count of gold of
 * the buyer's account of [typeId], which only that account (and the notes of it the buyer carries) pays. Players read
 * it by its notes' name, [currencyName]. [id] is stored on the gun; [typeId] is stored on the sale. Don't rename either.
 */
internal enum class WinningsAccount(
    val id: String,
    /** The economy's account type: the character's winnings. */
    val typeId: String,
    /** The economy's currency id of its notes as a kind of special note. */
    val noteKind: String,
    /** What one of its notes is called. */
    val noteName: String,
    /** The account as players know it. */
    val description: String,
) {
    PONY("pony", "sneakyhorses:winnings", "princess", "Princess Dollar", "pony winnings"),
    CASINO("casino", "sneakycasino:winnings", "spacevegas", "Space Vegas Dollar", "casino winnings"),
    ;

    /** How a price in it reads: `10k Princess Dollars`. */
    val currencyName: String get() = "${noteName}s"

    /** The first line of a refused purchase; the economy's shortfall text (statement 95) follows it. */
    val notEnough: String get() = "Your $description and the $noteName notes you carry don't cover this."

    /** The same when its own notes are for sale, which the buyer's notes don't pay for. */
    val notEnoughForNotes: String get() = "Your $description don't cover this, and $noteName notes can't buy $noteName notes."

    companion object {
        fun fromId(id: String): WinningsAccount? = entries.firstOrNull { it.id == id }

        fun fromTypeId(typeId: String): WinningsAccount? = entries.firstOrNull { it.typeId == typeId }
    }
}
