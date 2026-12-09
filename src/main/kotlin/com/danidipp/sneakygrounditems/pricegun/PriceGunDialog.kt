package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.config.Constants
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.entity.Player
import com.sneakyeconomy.api.money.Unit as CoinUnit
import java.math.BigDecimal

/**
 * The Price Gun menu's "type an exact price" dialog for the gun in [gunSlot], with a choice of whether the price is
 * for the whole stack or each item. Either button returns to the menu through [back].
 */
internal object PriceGunDialog {
    private val PRICE = Regex(
        """(\d[\d .,'_]*|[.,]\d+)\s*(?:(thousand|k|million|mill|mil|m|billion|bil|b)(?![a-z]))?\s*([a-z]+)?""",
        RegexOption.IGNORE_CASE,
    )
    private val MULTIPLIERS = listOf("k", "thousand").associateWith { 1_000L } +
        listOf("m", "mil", "mill", "million").associateWith { 1_000_000L } +
        listOf("b", "bil", "billion").associateWith { 1_000_000_000L }
    private val CURRENCY_WORDS = PriceGunMode.entries.mapNotNull { it.unit }.flatMap { listOf(it, it + "s", it.take(1)) }.toSet() + setOf("pennies", "coin", "coins")

    /**
     * Reads a price the way players write one: `1500`, `1,500`, `1.500`, `1 500`, `1.5k`, `1,3m`, `2 million`,
     * `500 gold`. Without a suffix, a lone `.` or `,` before exactly three digits separates thousands; anything else
     * is a decimal point, and the price must come out whole. Capped at the sell limit; null when it can't be read.
     */
    fun parsePrice(raw: String): Int? {
        val match = PRICE.matchEntire(raw.trim()) ?: return null
        val (number, suffix, word) = match.destructured
        if (word.isNotEmpty() && word.lowercase() !in CURRENCY_WORDS) return null
        val multiplier = if (suffix.isEmpty()) 1L else MULTIPLIERS.getValue(suffix.lowercase())
        val value = parseNumber(number.filterNot { it == ' ' || it == '\'' || it == '_' }, decimalLikely = suffix.isNotEmpty())
            ?.multiply(BigDecimal.valueOf(multiplier)) ?: return null
        if (value.stripTrailingZeros().scale() > 0) return null
        return value.min(BigDecimal.valueOf(Constants.MAX_SELL_PRICE.toLong())).toInt()
    }

    /** [number] holds digits, `.` and `,`. Which of those is the decimal point is worked out from their positions. */
    private fun parseNumber(number: String, decimalLikely: Boolean): BigDecimal? {
        val separators = number.filter { it == '.' || it == ',' }
        if (separators.isEmpty()) return BigDecimal(number)
        val last = separators.last()
        val lastIndex = number.lastIndexOf(last)
        val decimal = when {
            separators.toSet().size > 1 -> separators.count { it == last } == 1
            separators.length > 1 -> false
            else -> decimalLikely || number.length - lastIndex - 1 != 3 || lastIndex == 0
        }
        val whole = if (decimal) number.substring(0, lastIndex) else number
        val fraction = if (decimal) number.substring(lastIndex + 1) else ""
        val groups = whole.split('.', ',')
        if (groups.size > 1 && (groups.first().isEmpty() || groups.drop(1).any { it.length != 3 })) return null
        if (groups.any { !it.all(Char::isDigit) } || fraction.any { !it.isDigit() }) return null
        return BigDecimal(groups.joinToString("").ifEmpty { "0" } + "." + fraction.ifEmpty { "0" })
    }

    fun show(
        player: Player,
        gunSlot: Int,
        mode: PriceGunMode,
        unit: CoinUnit,
        back: (Player) -> Unit,
        error: Component? = null,
        basis: PriceBasis? = null,
    ) {
        val gun = PriceGunSettings.gunAt(player, gunSlot) ?: return
        val settings = PriceGunSettings.of(gun)
        val current = settings.price(unit.id())
        val selected = basis ?: settings.basis
        val body = buildList {
            add(DialogBody.plainMessage(Component.text("Type the ${mode.label} price this gun sets, for the whole stack or for each item in it.")))
            if (error != null) add(DialogBody.plainMessage(error))
        }
        val confirm = ActionButton.create(
            Component.text("Set price", NamedTextColor.GREEN), Component.text("Use this ${mode.label} price"), 100,
            DialogAction.customClick({ response, audience ->
                val who = audience as? Player ?: return@customClick
                val chosen = response.getText(BASIS_INPUT)?.let(PriceBasis::fromId) ?: selected
                val price = parsePrice(response.getText("price").orEmpty())
                if (price == null || price < PriceGunSettings.MIN_PRICE) {
                    show(who, gunSlot, mode, unit, back, Component.text("Type a price of at least 1, like 1500, 1.5k or 2m.", NamedTextColor.RED), chosen)
                    return@customClick
                }
                if (PriceGunSettings.update(who, gunSlot) { it.withBasis(chosen).withPrice(unit.id(), price.toLong()) } != null) {
                    PriceGunEffects.playPriceSet(who)
                    back(who)
                }
            }, ClickCallback.Options.builder().uses(1).build()),
        )
        val cancel = ActionButton.create(
            Component.text("Cancel"), null, 100,
            DialogAction.customClick({ _, audience ->
                (audience as? Player)?.let(back)
            }, ClickCallback.Options.builder().uses(1).build()),
        )
        val dialog = Dialog.create { factory ->
            factory.empty()
                .base(
                    DialogBase.builder(Component.text("Set ${mode.label} price", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .body(body)
                        .inputs(
                            listOf(
                                DialogInput.text("price", Component.text("Price (${mode.label})"))
                                    .initial(PriceFormat.format(current))
                                    .maxLength(13)
                                    .build(),
                                DialogInput.singleOption(
                                    BASIS_INPUT,
                                    Component.text("Price for"),
                                    PriceBasis.entries.map { option ->
                                        SingleOptionDialogInput.OptionEntry.create(
                                            option.id,
                                            Component.text(if (option == PriceBasis.EACH) "Each item" else "Whole stack"),
                                            option == selected,
                                        )
                                    },
                                ).build(),
                            ),
                        )
                        .build(),
                )
                .type(DialogType.confirmation(confirm, cancel))
        }
        player.showDialog(dialog)
    }

    private const val BASIS_INPUT = "basis"
}
