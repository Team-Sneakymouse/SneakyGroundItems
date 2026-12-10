package com.danidipp.sneakygrounditems.model

internal enum class GroundItemState(val id: String) {
    NORMAL("normal"),
    SALE("sale"),
    PAYMENT("payment"),
    STOLEN("stolen"),

    /** A collected payment for a restocked sale item that could not be restocked: shows the SOLD OUT sign. */
    SOLD_OUT("sold_out"),
    ;

    val isLockedLike: Boolean
        get() = this != NORMAL

    companion object {
        fun fromId(id: String): GroundItemState? = entries.firstOrNull { it.id == id }
    }
}
