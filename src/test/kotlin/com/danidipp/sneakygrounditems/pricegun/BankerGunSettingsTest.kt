package com.danidipp.sneakygrounditems.pricegun

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals

class BankerGunSettingsTest {
    @Test
    fun `a gun without settings sells for 5 Princess Dollars per stack`() {
        val settings = BankerGunSettings()
        assertEquals(StoredPrice.Winnings(WinningsAccount.PONY, 5), settings.salePrice(12))
        assertEquals("5 Princess Dollars", settings.priceText())
    }

    @Test
    fun `a per item price sells the stack for the price times its size`() {
        val settings = BankerGunSettings(WinningsAccount.CASINO, 1_000, PriceBasis.EACH)
        assertEquals(StoredPrice.Winnings(WinningsAccount.CASINO, 3_000), settings.salePrice(3))
        assertEquals("1k Space Vegas Dollars each", settings.priceText())
    }

    @Test
    fun `copying a sale takes its account and the price of one item when it divides evenly`() {
        val gun = BankerGunSettings(WinningsAccount.PONY, 5, PriceBasis.EACH)
        assertEquals(
            BankerGunSettings(WinningsAccount.CASINO, 500, PriceBasis.EACH),
            gun.copySale(StoredPrice.Winnings(WinningsAccount.CASINO, 1_500), 3),
        )
    }

    @Test
    fun `copying a sale that does not divide evenly takes the total per stack`() {
        val gun = BankerGunSettings(WinningsAccount.PONY, 5, PriceBasis.EACH)
        assertEquals(
            BankerGunSettings(WinningsAccount.PONY, 1_000, PriceBasis.STACK),
            gun.copySale(StoredPrice.Winnings(WinningsAccount.PONY, 1_000), 3),
        )
    }

    @Test
    fun `the default lore block matches the definition's`() {
        val definition = listOf("Sells items", "", "Price: 5 Princess Dollars", "Paid from: pony winnings").map(Component::text)
        val plain = { lore: List<Component> -> lore.map(PlainTextComponentSerializer.plainText()::serialize) }
        assertEquals(plain(definition), plain(PriceGunLore.build(definition, BankerGunSettings().loreLines())))
    }
}
