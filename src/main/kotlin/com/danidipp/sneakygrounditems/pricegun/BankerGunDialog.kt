package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.commerce.PriceFormat
import com.danidipp.sneakygrounditems.model.WinningsAccount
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

/**
 * The Banker Price Gun's menu (F with the gun): one dialog to choose the winnings account, type the price in gold of
 * it, and whether that price is for the whole stack or each item. "Set" stores them on the gun in [show]'s gunSlot.
 */
internal object BankerGunDialog {
    private const val ACCOUNT_INPUT = "account"
    private const val PRICE_INPUT = "price"
    private const val BASIS_INPUT = "basis"

    /** [error], [account] and [basis] carry what the player had chosen when a typed price could not be read. */
    fun show(
        player: Player,
        gunSlot: Int,
        error: Component? = null,
        account: WinningsAccount? = null,
        basis: PriceBasis? = null,
        onSet: (Player, BankerGunSettings) -> Unit,
    ) {
        val gun = BankerGunSettings.gunAt(player, gunSlot) ?: return
        val settings = BankerGunSettings.of(gun)
        val selectedAccount = account ?: settings.account
        val selectedBasis = basis ?: settings.basis
        val body = buildList {
            add(
                DialogBody.plainMessage(
                    Component.text(
                        "Sell for a buyer's winnings: they pay only from that account and the notes of it they carry. " +
                            "The price is in gold of that account; you collect it as gold into your wallet.",
                    ),
                ),
            )
            if (error != null) add(DialogBody.plainMessage(error))
        }
        val confirm = ActionButton.create(
            Component.text("Set price", NamedTextColor.GREEN), Component.text("Use this price"), 100,
            DialogAction.customClick({ response, audience ->
                val who = audience as? Player ?: return@customClick
                val chosenAccount = response.getText(ACCOUNT_INPUT)?.let(WinningsAccount::fromId) ?: selectedAccount
                val chosenBasis = response.getText(BASIS_INPUT)?.let(PriceBasis::fromId) ?: selectedBasis
                val price = PriceGunDialog.parsePrice(response.getText(PRICE_INPUT).orEmpty())
                if (price == null || price < PriceGunSettings.MIN_PRICE) {
                    show(
                        who, gunSlot,
                        Component.text("Type a price of at least 1, like 1500, 1.5k or 2m.", NamedTextColor.RED),
                        chosenAccount, chosenBasis, onSet,
                    )
                    return@customClick
                }
                val stored = BankerGunSettings.update(who, gunSlot) {
                    it.copy(account = chosenAccount, price = PriceGunSettings.clampPrice(price.toLong()), basis = chosenBasis)
                } ?: return@customClick
                PriceGunEffects.playPriceSet(who)
                onSet(who, stored)
            }, ClickCallback.Options.builder().uses(1).build()),
        )
        val cancel = ActionButton.create(Component.text("Cancel"), null, 100, null)
        val dialog = Dialog.create { factory ->
            factory.empty()
                .base(
                    DialogBase.builder(Component.text("Banker Price Gun", NamedTextColor.LIGHT_PURPLE))
                        .canCloseWithEscape(true)
                        .body(body)
                        .inputs(
                            listOf(
                                DialogInput.singleOption(
                                    ACCOUNT_INPUT,
                                    Component.text("Paid in"),
                                    WinningsAccount.entries.map { option ->
                                        SingleOptionDialogInput.OptionEntry.create(
                                            option.id,
                                            Component.text("${option.currencyName} (${option.description})"),
                                            option == selectedAccount,
                                        )
                                    },
                                ).build(),
                                DialogInput.text(PRICE_INPUT, Component.text("Price (gold of that account)"))
                                    .initial(PriceFormat.format(settings.price))
                                    .maxLength(13)
                                    .build(),
                                DialogInput.singleOption(
                                    BASIS_INPUT,
                                    Component.text("Price for"),
                                    PriceBasis.entries.map { option ->
                                        SingleOptionDialogInput.OptionEntry.create(
                                            option.id,
                                            Component.text(if (option == PriceBasis.EACH) "Each item" else "Whole stack"),
                                            option == selectedBasis,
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
}
