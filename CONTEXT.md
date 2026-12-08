# SneakyGroundItems

SneakyGroundItems manages player-placed ground items and their commerce lifecycle inside plots.

## Language

**Sale item**:
A ground item that is currently listed for sale on a plot. Each sale item occupies one slot in the plot sale-item limit.
_Avoid_: Sellable item, listed ground item

**Locked ground item**:
A normal ground item with any lock mode: temporary, permanent, or plot. Any of them can also be a **showoff lock** (the Price Gun's Showoff mode), which keeps showing the item's name as a ground-item label; unlocking or lock expiry ends it.
_Avoid_: Bound item

**Nearby ground item**:
A loaded ground-item display whose location lies within a three-dimensional spherical radius centered on the player. Each display counts once regardless of its represented stack amount, and counting never loads chunks.
_Avoid_: Horizontally nearby ground item

**Stolen item**:
A ground representation marking that a sale item has been stolen and may be restored by a plot member. It preserves the sale listing and its sale-limit slot, displays the dark-red label “Stolen Item,” and does not represent a collectible physical item.
_Avoid_: Stolen goods, stolen-goods token

**Stolen-goods token**:
The MagicItem awarded to a player who successfully steals a sale item. If the player cannot carry it, it is dropped at their feet.
_Avoid_: Stolen item

**Stealable sale item**:
A sale item that can be recreated from its MagicItem definition without losing meaningful instance state. Expiry-bearing items and partially damaged items are not stealable.
_Avoid_: Any sale item

**Sell**:
The action that lists a normal ground item for sale or reprices an existing sale item. Payment and stolen items are never valid sell targets.
_Avoid_: Reprice as a separate action

**Price**:
One amount of SneakyEconomy's coin currency, in base units, stored on the display as `ground_item_amount`. Gold, silver and penny are only how a price is typed and shown (their values come from the economy's coin). Prices written before the economy (`ground_item_currency` and `ground_item_price`, a unit and a count) are read and converted, and never rewritten for the cutover's sake: a display keeps them until a player changes it (sells or re-prices it with the Price Gun, buys it), which writes the new key and removes the old ones. One in diamond or mythril, which the economy does not know, stays in the world, cannot be bought or collected, and is logged once per server run. A Price Gun price stops at 10,000,000 of the unit it is set in (gold, silver or pennies), as when a price was a count of one currency.

**Payment item**:
What a sale item becomes when someone buys it. The buyer pays (carried cash, then the wallet of the character they wear, never the bank) into an economy account of the type `sneakygrounditems:payment`, one per payment item, keyed by its UUID. The item is handed over only after the economy took the price, and the price is refunded if it cannot be handed over. Any plot member collects it: all of the account goes into the wallet of the character they wear, and then the payment item goes. If a payment item disappears any other way, its money stays in its account. Plot members take sale items for free. A payment item from before the economy keeps its old price keys. Its amount moves into its account by a transfer keyed with its UUID from `world/sneakygrounditems:migration`, sent whenever it is seen (chunk load or click): the economy answers `Done` once and `Repeat` ever after, so it moves once. Whether it moved is not written on the display; the plugin remembers the answer for the server run, does not send a display answered `Done` or `Repeat` again in that run, and makes collecting wait until it has the answer.

**Rollback**:
The old plugin jar finds every display from before the cutover that nobody touched as it was, old price keys included, without restoring the world; an old payment item collected there is paid the old way while the amount it moved in stays in its account, and a later cutover on kept books answers `Repeat` for it. Displays changed or created since the cutover carry only `ground_item_amount`, which the old plugin cannot read, and a collected old payment item is gone.

**Price Gun**:
The magic item `item-pricegun`. Right-click applies its selected mode to the ground item the player aims at, up to 12 blocks away: sell in Gold, Silver or Penny, lock, unlock, or showoff lock. F opens the menu for choosing the mode and price; its exact-price dialog also sets whether that price is **per stack** (the sale price as typed) or **per item** (multiplied by the size of each stack it hits; a shot whose total would pass 10,000,000 of the gun's unit fizzles). The sale itself always stores the total as a base amount, so buyers see the total with the per-item price in brackets either way. Shift+F while aiming at a sale item copies that item's price into the gun, in the largest of gold, silver and penny it is a whole number of; a per-item gun copies the price of one item when the total divides evenly by the stack size, and otherwise copies the total and switches to per stack. The mode, a price for each of gold, silver and penny, and basis are stored on the gun itself (PDC keys `sneakygrounditems:pricegun_mode`, `sneakygrounditems:pricegun_price_<unit>` and `sneakygrounditems:pricegun_basis`), so handing a gun to someone hands over its settings. A gun without them starts on Gold at price 5, per stack.
_Avoid_: Lock gun (the old single-mode guns now turn into the Price Gun)

**Pop**:
A player-controlled cleanup that returns nearby unlocked normal ground items to physical item form. It never affects locked, sale, payment, or stolen items.
_Avoid_: Delete, purge
