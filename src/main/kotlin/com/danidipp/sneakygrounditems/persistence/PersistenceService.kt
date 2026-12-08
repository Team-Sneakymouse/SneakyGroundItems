package com.danidipp.sneakygrounditems.persistence

import com.danidipp.sneakygrounditems.lock.LockService
import com.danidipp.sneakygrounditems.model.GroundItemState
import com.danidipp.sneakygrounditems.model.SaleSnapshot
import com.danidipp.sneakygrounditems.model.StoredPrice
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.entity.Interaction
import org.bukkit.entity.ItemDisplay
import org.bukkit.entity.TextDisplay
import org.bukkit.block.BlockFace
import org.bukkit.persistence.PersistentDataHolder
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import java.util.UUID
import org.joml.Vector3f

internal class PersistenceService(plugin: Plugin) {
    private val kindKey = NamespacedKey(plugin, "ground_item_kind")
    private val legacyKindKey = legacyKey("ground_item_kind")
    private val pairIdKey = NamespacedKey(plugin, "ground_item_pair_id")
    private val legacyPairIdKey = legacyKey("ground_item_pair_id")
    private val partnerUuidKey = NamespacedKey(plugin, "ground_item_partner_uuid")
    private val legacyPartnerUuidKey = legacyKey("ground_item_partner_uuid")
    private val faceKey = NamespacedKey(plugin, "ground_item_face")
    private val legacyFaceKey = legacyKey("ground_item_face")
    private val stateKey = NamespacedKey(plugin, "ground_item_state")
    // The price as the seller set it: a coin's unit id and a count of it.
    private val unitKey = NamespacedKey(plugin, "ground_item_currency")
    private val countKey = NamespacedKey(plugin, "ground_item_price")
    /** A price in base units alone, written by test builds of the economy branch. Read, never written for a new price. */
    private val amountKey = NamespacedKey(plugin, "ground_item_amount")
    /** On a payment display: its buyer paid into its economy account, so it has no money from before the economy to move in. */
    private val paidIntoEconomyKey = NamespacedKey(plugin, "ground_item_paid_into_economy")
    // Persisted key names predate STOLEN and remain unchanged for PAYMENT compatibility.
    private val saleMagicItemIdKey = NamespacedKey(plugin, "ground_item_payment_magicitem_id")
    private val saleItemAmountKey = NamespacedKey(plugin, "ground_item_payment_item_amount")
    private val saleOriginalScaleKey = NamespacedKey(plugin, "ground_item_sale_original_scale")
    private val creatorNameKey = NamespacedKey(plugin, "ground_item_creator_name")
    private val permanentLockModeKey = NamespacedKey(plugin, "ground_item_lock_mode")
    private val legacyPermanentLockModeKey = legacyKey("ground_item_lock_mode")
    private val temporaryLockDateKey = NamespacedKey(plugin, "ground_item_temporary_lock_date")
    private val legacyTemporaryLockDateKey = legacyKey("ground_item_temporary_lock_date")
    private val showoffKey = NamespacedKey(plugin, "ground_item_showoff")

    fun isGroundItem(entity: Entity): Boolean {
        return hasString(entity, kindKey, legacyKindKey)
    }

    fun isGroundItemDisplay(entity: Entity): Boolean {
        return entity is ItemDisplay && hasKind(entity, KIND_DISPLAY)
    }

    fun isGroundItemText(entity: Entity): Boolean {
        return entity is TextDisplay && hasKind(entity, KIND_TEXT)
    }

    fun isLegacyInteraction(entity: Entity): Boolean {
        return entity is Interaction && hasKind(entity, KIND_INTERACTION)
    }

    fun tagDisplay(display: ItemDisplay) {
        writeString(display, kindKey, KIND_DISPLAY)
        removeString(display, legacyKindKey)
        display.addScoreboardTag(GROUND_ITEM_TAG)
    }

    fun tagText(display: TextDisplay) {
        writeString(display, kindKey, KIND_TEXT)
        removeString(display, legacyKindKey)
        display.addScoreboardTag(GROUND_ITEM_TAG)
    }

    fun getGroundItemState(entity: PersistentDataHolder): GroundItemState {
        val rawValue = entity.persistentDataContainer.get(stateKey, PersistentDataType.STRING) ?: return GroundItemState.NORMAL
        return GroundItemState.fromId(rawValue) ?: GroundItemState.NORMAL
    }

    fun setGroundItemState(entity: PersistentDataHolder, state: GroundItemState) {
        if (state == GroundItemState.NORMAL) {
            entity.persistentDataContainer.remove(stateKey)
            return
        }

        entity.persistentDataContainer.set(stateKey, PersistentDataType.STRING, state.id)
    }

    /**
     * The coin and count when they are stored, else a base amount from a test build; null when neither reads. Reading
     * never writes: a price from before the economy stays as it is.
     */
    fun getStoredPrice(entity: PersistentDataHolder): StoredPrice? {
        val data = entity.persistentDataContainer
        val unit = data.get(unitKey, PersistentDataType.STRING)
        if (unit != null) {
            val count = data.get(countKey, PersistentDataType.STRING)?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
            return StoredPrice.Coins(unit, count)
        }
        val amount = data.get(amountKey, PersistentDataType.STRING) ?: return null
        return amount.toLongOrNull()?.takeIf { it >= 0 }?.let(StoredPrice::Base)
    }

    /**
     * Writes [price] in its own shape and removes the other one. A price is only written when a player changes the
     * display (sells, re-prices, buys, steals or restores it): nothing rewrites a price from before the economy for its
     * own sake.
     */
    fun setStoredPrice(entity: PersistentDataHolder, price: StoredPrice?) {
        val data = entity.persistentDataContainer
        when (price) {
            null -> {
                data.remove(unitKey)
                data.remove(countKey)
                data.remove(amountKey)
            }
            is StoredPrice.Coins -> {
                data.set(unitKey, PersistentDataType.STRING, price.unit)
                data.set(countKey, PersistentDataType.STRING, price.count.toString())
                data.remove(amountKey)
            }
            is StoredPrice.Base -> {
                data.remove(unitKey)
                data.remove(countKey)
                data.set(amountKey, PersistentDataType.STRING, price.amount.toString())
            }
        }
    }

    /** Sets the price as a count of a coin, as the seller set it. */
    fun setPrice(entity: PersistentDataHolder, unit: String, count: Long) = setStoredPrice(entity, StoredPrice.Coins(unit, count))

    /**
     * Whether this payment display's buyer paid into its economy account. A payment display without it, priced in coins,
     * is from before the economy and its money moves in once ([com.danidipp.sneakygrounditems.migration.LegacyPriceService]).
     */
    fun isPaidIntoEconomy(entity: PersistentDataHolder): Boolean =
        entity.persistentDataContainer.has(paidIntoEconomyKey, PersistentDataType.BYTE)

    fun setPaidIntoEconomy(entity: PersistentDataHolder, paid: Boolean) {
        if (paid) {
            entity.persistentDataContainer.set(paidIntoEconomyKey, PersistentDataType.BYTE, 1)
        } else {
            entity.persistentDataContainer.remove(paidIntoEconomyKey)
        }
    }

    fun getSaleMagicItemId(entity: PersistentDataHolder): String? {
        return entity.persistentDataContainer.get(saleMagicItemIdKey, PersistentDataType.STRING)
    }

    fun setSaleMagicItemId(entity: PersistentDataHolder, magicItemId: String?) {
        val data = entity.persistentDataContainer
        if (magicItemId.isNullOrBlank()) {
            data.remove(saleMagicItemIdKey)
            return
        }

        data.set(saleMagicItemIdKey, PersistentDataType.STRING, magicItemId)
    }

    fun getSaleItemAmount(entity: PersistentDataHolder): Int? {
        val rawValue = entity.persistentDataContainer.get(saleItemAmountKey, PersistentDataType.STRING) ?: return null
        return rawValue.toIntOrNull()?.takeIf { it > 0 }
    }

    fun setSaleItemAmount(entity: PersistentDataHolder, amount: Int?) {
        val data = entity.persistentDataContainer
        if (amount == null || amount <= 0) {
            data.remove(saleItemAmountKey)
            return
        }

        data.set(saleItemAmountKey, PersistentDataType.STRING, amount.toString())
    }

    fun getSaleSnapshot(entity: PersistentDataHolder): SaleSnapshot? {
        val magicItemId = getSaleMagicItemId(entity) ?: return null
        val itemAmount = getSaleItemAmount(entity) ?: return null
        val price = getStoredPrice(entity) ?: return null
        val originalScale = getOriginalSaleScale(entity) ?: return null
        return SaleSnapshot(magicItemId, itemAmount, price, originalScale)
    }

    fun setSaleSnapshot(entity: PersistentDataHolder, snapshot: SaleSnapshot?) {
        if (snapshot == null) {
            setSaleMagicItemId(entity, null)
            setSaleItemAmount(entity, null)
            setOriginalSaleScale(entity, null)
            return
        }

        setSaleMagicItemId(entity, snapshot.magicItemId)
        setSaleItemAmount(entity, snapshot.itemAmount)
        setStoredPrice(entity, snapshot.price)
        setOriginalSaleScale(entity, snapshot.originalScale)
    }

    private fun getOriginalSaleScale(entity: PersistentDataHolder): Vector3f? {
        val rawValue = entity.persistentDataContainer.get(saleOriginalScaleKey, PersistentDataType.STRING) ?: return null
        val parts = rawValue.split(',')
        if (parts.size != 3) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        val z = parts[2].toFloatOrNull() ?: return null
        return Vector3f(x, y, z)
    }

    private fun setOriginalSaleScale(entity: PersistentDataHolder, scale: Vector3f?) {
        val data = entity.persistentDataContainer
        if (scale == null) {
            data.remove(saleOriginalScaleKey)
            return
        }
        data.set(saleOriginalScaleKey, PersistentDataType.STRING, "${scale.x},${scale.y},${scale.z}")
    }

    fun getCreatorName(entity: PersistentDataHolder): String? {
        return entity.persistentDataContainer.get(creatorNameKey, PersistentDataType.STRING)
    }

    fun setCreatorName(entity: PersistentDataHolder, playerName: String?) {
        val data = entity.persistentDataContainer
        if (playerName == null) {
            data.remove(creatorNameKey)
            return
        }

        data.set(creatorNameKey, PersistentDataType.STRING, playerName)
    }

    fun getPartnerUuid(entity: PersistentDataHolder): UUID? {
        val partnerId = getString(entity, partnerUuidKey, legacyPartnerUuidKey) ?: return null
        return runCatching { UUID.fromString(partnerId) }.getOrNull()
    }

    fun setPartnerUuid(entity: PersistentDataHolder, partnerUuid: UUID?) {
        if (partnerUuid == null) {
            removeString(entity, partnerUuidKey, legacyPartnerUuidKey)
            return
        }

        writeString(entity, partnerUuidKey, partnerUuid.toString())
        removeString(entity, legacyPartnerUuidKey)
    }

    fun getFace(entity: PersistentDataHolder): BlockFace? {
        val rawValue = getString(entity, faceKey, legacyFaceKey) ?: return null
        return runCatching { BlockFace.valueOf(rawValue) }.getOrNull()
    }

    fun setFace(entity: PersistentDataHolder, face: BlockFace?) {
        if (face == null) {
            removeString(entity, faceKey, legacyFaceKey)
            return
        }

        writeString(entity, faceKey, face.name)
        removeString(entity, legacyFaceKey)
    }

    fun clearCommerceData(entity: PersistentDataHolder) {
        setGroundItemState(entity, GroundItemState.NORMAL)
        setStoredPrice(entity, null)
        setPaidIntoEconomy(entity, false)
        setSaleMagicItemId(entity, null)
        setSaleItemAmount(entity, null)
        setOriginalSaleScale(entity, null)
        setPartnerUuid(entity, null)
    }

    fun getLockMode(entity: PersistentDataHolder): LockService.LockMode {
        return when {
            getString(entity, permanentLockModeKey, legacyPermanentLockModeKey) == PLOT_LOCK_VALUE -> LockService.LockMode.PLOT
            getString(entity, permanentLockModeKey, legacyPermanentLockModeKey) == PERMANENT_LOCK_VALUE -> LockService.LockMode.PERMANENT
            getString(entity, temporaryLockDateKey, legacyTemporaryLockDateKey) != null -> LockService.LockMode.TEMPORARY
            else -> LockService.LockMode.NONE
        }
    }

    fun getTemporaryLockDate(entity: PersistentDataHolder): String? {
        return getString(entity, temporaryLockDateKey, legacyTemporaryLockDateKey)
    }

    fun setPermanentLock(display: ItemDisplay) {
        writeString(display, permanentLockModeKey, PERMANENT_LOCK_VALUE)
        removeString(display, legacyPermanentLockModeKey)
        clearTemporaryLock(display)
    }

    fun setPlotLock(display: ItemDisplay) {
        writeString(display, permanentLockModeKey, PLOT_LOCK_VALUE)
        removeString(display, legacyPermanentLockModeKey)
        clearTemporaryLock(display)
    }

    fun setTemporaryLock(display: ItemDisplay, date: String) {
        clearPermanentLock(display)
        writeString(display, temporaryLockDateKey, date)
        removeString(display, legacyTemporaryLockDateKey)
    }

    fun clearTemporaryLock(display: ItemDisplay) {
        removeString(display, temporaryLockDateKey, legacyTemporaryLockDateKey)
    }

    fun clearPermanentLock(display: ItemDisplay) {
        removeString(display, permanentLockModeKey, legacyPermanentLockModeKey)
    }

    fun clearLock(display: ItemDisplay) {
        clearPermanentLock(display)
        clearTemporaryLock(display)
        setShowoff(display, false)
    }

    /** Showoff rides on top of a lock mode and is cleared with it. */
    fun isShowoff(entity: PersistentDataHolder): Boolean {
        return entity.persistentDataContainer.has(showoffKey, PersistentDataType.BYTE)
    }

    fun setShowoff(entity: PersistentDataHolder, showoff: Boolean) {
        if (showoff) {
            entity.persistentDataContainer.set(showoffKey, PersistentDataType.BYTE, 1)
        } else {
            entity.persistentDataContainer.remove(showoffKey)
        }
    }

    fun resolveDisplay(uuid: UUID): ItemDisplay? {
        return Bukkit.getEntity(uuid) as? ItemDisplay
    }

    fun resolveTextDisplay(uuid: UUID): TextDisplay? {
        return Bukkit.getEntity(uuid) as? TextDisplay
    }

    fun removeDisplay(display: ItemDisplay) {
        display.remove()
    }

    fun removeTextDisplay(display: TextDisplay) {
        display.remove()
    }

    fun cleanupLegacyDisplay(display: ItemDisplay): Boolean {
        var changed = false
        changed = migrateString(display, kindKey, legacyKindKey) || changed
        changed = migrateString(display, permanentLockModeKey, legacyPermanentLockModeKey) || changed
        changed = migrateString(display, temporaryLockDateKey, legacyTemporaryLockDateKey) || changed
        changed = migrateString(display, faceKey, legacyFaceKey) || changed
        if (!hasString(display, kindKey, legacyKindKey)) {
            writeString(display, kindKey, KIND_DISPLAY)
            changed = true
        }
        if (display.scoreboardTags.none { it == GROUND_ITEM_TAG }) {
            display.addScoreboardTag(GROUND_ITEM_TAG)
            changed = true
        }
        changed = removeString(display, legacyKindKey) || changed
        changed = removeString(display, pairIdKey, legacyPairIdKey) || changed
        return changed
    }

    fun needsLegacyDisplayCleanup(display: ItemDisplay): Boolean {
        val data = display.persistentDataContainer
        return (!data.has(kindKey, PersistentDataType.STRING) && data.has(legacyKindKey, PersistentDataType.STRING)) ||
            (!data.has(permanentLockModeKey, PersistentDataType.STRING) && data.has(legacyPermanentLockModeKey, PersistentDataType.STRING)) ||
            (!data.has(temporaryLockDateKey, PersistentDataType.STRING) && data.has(legacyTemporaryLockDateKey, PersistentDataType.STRING)) ||
            (!data.has(faceKey, PersistentDataType.STRING) && data.has(legacyFaceKey, PersistentDataType.STRING)) ||
            !hasString(display, kindKey, legacyKindKey) ||
            display.scoreboardTags.none { it == GROUND_ITEM_TAG } ||
            data.has(legacyKindKey, PersistentDataType.STRING) ||
            data.has(pairIdKey, PersistentDataType.STRING) ||
            data.has(legacyPairIdKey, PersistentDataType.STRING) ||
            data.has(legacyFaceKey, PersistentDataType.STRING)
    }

    fun getLegacyPartnerUuid(entity: PersistentDataHolder): UUID? {
        return getPartnerUuid(entity)
    }

    private fun hasKind(entity: Entity, expectedKind: String): Boolean {
        return getString(entity, kindKey, legacyKindKey) == expectedKind
    }

    private fun legacyKey(key: String): NamespacedKey {
        return NamespacedKey.fromString("sneakymisc:$key")
            ?: throw IllegalStateException("Failed to create legacy key sneakymisc:$key")
    }

    private fun getString(holder: PersistentDataHolder, key: NamespacedKey, legacyKey: NamespacedKey): String? {
        val data = holder.persistentDataContainer
        return data.get(key, PersistentDataType.STRING) ?: data.get(legacyKey, PersistentDataType.STRING)
    }

    private fun writeString(holder: PersistentDataHolder, key: NamespacedKey, value: String) {
        holder.persistentDataContainer.set(key, PersistentDataType.STRING, value)
    }

    private fun migrateString(holder: PersistentDataHolder, key: NamespacedKey, legacyKey: NamespacedKey): Boolean {
        val data = holder.persistentDataContainer
        if (data.has(key, PersistentDataType.STRING)) return false

        val legacyValue = data.get(legacyKey, PersistentDataType.STRING) ?: return false
        data.set(key, PersistentDataType.STRING, legacyValue)
        return true
    }

    private fun removeString(holder: PersistentDataHolder, key: NamespacedKey): Boolean {
        val data = holder.persistentDataContainer
        val hadValue = data.has(key, PersistentDataType.STRING)
        if (hadValue) {
            data.remove(key)
        }
        return hadValue
    }

    private fun removeString(holder: PersistentDataHolder, key: NamespacedKey, legacyKey: NamespacedKey): Boolean {
        val data = holder.persistentDataContainer
        val hadCurrentValue = data.has(key, PersistentDataType.STRING)
        val hadLegacyValue = data.has(legacyKey, PersistentDataType.STRING)
        if (hadCurrentValue) {
            data.remove(key)
        }
        if (hadLegacyValue) {
            data.remove(legacyKey)
        }
        return hadCurrentValue || hadLegacyValue
    }

    private fun hasString(holder: PersistentDataHolder, key: NamespacedKey, legacyKey: NamespacedKey): Boolean {
        val data = holder.persistentDataContainer
        return data.has(key, PersistentDataType.STRING) || data.has(legacyKey, PersistentDataType.STRING)
    }

    private companion object {
        const val KIND_DISPLAY = "display"
        const val KIND_TEXT = "text"
        const val KIND_INTERACTION = "interaction"
        const val PERMANENT_LOCK_VALUE = "permanent"
        const val PLOT_LOCK_VALUE = "plot"
        const val GROUND_ITEM_TAG = "grounditem"
    }
}
