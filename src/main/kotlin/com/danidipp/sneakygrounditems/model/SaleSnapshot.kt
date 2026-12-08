package com.danidipp.sneakygrounditems.model

import org.joml.Vector3f

internal data class SaleSnapshot(
    val magicItemId: String,
    val itemAmount: Int,
    val price: StoredPrice,
    val originalScale: Vector3f,
)
