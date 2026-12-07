package com.danidipp.sneakygrounditems.pricegun

/** Whether a Price Gun's price is for the whole stack it hits or for each item in it. [id] is stored on the gun. */
internal enum class PriceBasis(val id: String) {
    STACK("stack"),
    EACH("each"),
    ;

    fun toggled(): PriceBasis = if (this == STACK) EACH else STACK

    companion object {
        fun fromId(id: String): PriceBasis? = entries.firstOrNull { it.id == id }
    }
}
