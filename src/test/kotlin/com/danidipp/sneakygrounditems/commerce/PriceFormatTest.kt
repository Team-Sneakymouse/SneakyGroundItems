package com.danidipp.sneakygrounditems.commerce

import com.danidipp.sneakygrounditems.model.StoredPrice
import com.danidipp.sneakygrounditems.model.WinningsAccount
import kotlin.test.Test
import kotlin.test.assertEquals

class PriceFormatTest {
    @Test fun roundAmountsUseShortSuffixes() {
        assertEquals("1m", PriceFormat.format(1_000_000))
        assertEquals("1.3m", PriceFormat.format(1_300_000))
        assertEquals("900k", PriceFormat.format(900_000))
        assertEquals("1.5k", PriceFormat.format(1_500))
        assertEquals("25k", PriceFormat.format(25_000))
        assertEquals("1b", PriceFormat.format(1_000_000_000L))
    }

    @Test fun amountsWithoutAnExactShortFormUseThousandsSeparators() {
        assertEquals("1,250,000", PriceFormat.format(1_250_000))
        assertEquals("1,234", PriceFormat.format(1_234))
        assertEquals("999,999,999", PriceFormat.format(999_999_999))
    }

    @Test fun smallAmountsStayPlain() {
        assertEquals("0", PriceFormat.format(0))
        assertEquals("999", PriceFormat.format(999))
    }

    private val coin = FakeEconomy.COIN

    @Test fun moneyShowsEachUnitItHasLargestFirst() {
        assertEquals("1 Gold, 3 Silver, 1 Penny", PriceFormat.money(coin.amount(2_651)))
        assertEquals("10m Gold", PriceFormat.money(coin.amount(25_000_000_000)))
        assertEquals("2 Pennies", PriceFormat.money(coin.amount(2)))
        assertEquals("0 Pennies", PriceFormat.money(coin.zero()))
    }

    @Test fun aPriceReadsInTheCoinItWasSetIn() {
        assertEquals("100 Penny", PriceFormat.coins("penny", 100))
        assertEquals("50 Silver", PriceFormat.coins("silver", 50))
        assertEquals("1.5m Gold", PriceFormat.coins("gold", 1_500_000))
        assertEquals("5 Diamond", PriceFormat.coins("diamond", 5))
    }

    @Test fun aWinningsPriceReadsInItsNotesAndItsPaymentInGold() {
        val pony = StoredPrice.Winnings(WinningsAccount.PONY, 10_000)
        val casino = StoredPrice.Winnings(WinningsAccount.CASINO, 1_500_000)
        assertEquals("10k Princess Dollars", PriceFormat.price(pony))
        assertEquals("1.5m Space Vegas Dollars", PriceFormat.price(casino))
        assertEquals("Princess Dollars", PriceFormat.name(pony))
        assertEquals("10k Gold", PriceFormat.payment(pony))
        assertEquals("100 Penny", PriceFormat.price(StoredPrice.Coins("penny", 100)))
        assertEquals("100 Penny", PriceFormat.payment(StoredPrice.Coins("penny", 100)))
    }

    @Test fun eachPriceIsACountOfTheSameCoinRoundedToOneDecimal() {
        assertEquals("3.3", PriceFormat.formatEach(10, 3))
        assertEquals("500k", PriceFormat.formatEach(1_000_000, 2))
        assertEquals("1,234.5", PriceFormat.formatEach(2_469, 2))
        assertEquals("0.3", PriceFormat.formatEach(1, 3))
    }
}
