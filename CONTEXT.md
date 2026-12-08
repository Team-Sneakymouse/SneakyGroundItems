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
A count of one coin, as the seller set it: `ground_item_currency` (the unit's id: `penny`, `silver` or `gold`) and `ground_item_price` (the count), written the same way before the economy and since. Everything a player sees reads in that coin and count (`100 Penny`, never turned into `2 Silver`). The money it stands for is worked out when it is needed (to charge, to pay out), as the count times the value of its unit in SneakyEconomy's coin currency at that moment. A display from a test build of the economy branch that has only `ground_item_amount` (base units) is read as the largest of gold, silver and penny that amount is a whole number of, and gets the two keys when a player next changes it. Reading a price never writes it. One in diamond or mythril, written before the economy, which the economy does not know, stays in the world without a label, cannot be bought or collected, and is logged once per server run. A price stops at 10,000,000 of the unit it is set in.

**Payment item**:
What a sale item becomes when someone buys it. It keeps the sale's coin and count, shows that coin, and says `100 Penny`. The buyer pays (carried cash, then the wallet of the character they wear, never the bank) into an economy account of the type `sneakygrounditems:payment`, one per payment item, keyed by its UUID; the purchase also writes `ground_item_paid_into_economy` on it. The item is handed over only after the economy took the price, and the price is refunded if it cannot be handed over. Any plot member collects it: all of the account goes into the wallet of the character they wear, and then the payment item goes. If a payment item disappears any other way, its money stays in its account. Plot members take sale items for free. A payment item from before the economy has the same price keys but not `ground_item_paid_into_economy`, and only such a one has money to move in. Its amount moves into its account by a transfer keyed with its UUID from `world/sneakygrounditems:migration`, sent whenever it is seen (chunk load or click): the economy answers `Done` once and `Repeat` ever after, so it moves once. Whether it moved is not written on the display; the plugin remembers the answer for the server run, does not send a display answered `Done` or `Repeat` again in that run, and makes collecting wait until it has the answer. A sale holds no money, so a sale from before the economy and one since are the same to the plugin: whoever buys either pays into its account and it becomes a payment item that carries `ground_item_paid_into_economy`.

**Rollback**:
The old plugin jar finds every display from before the cutover that nobody touched as it was, without restoring the world; an old payment item collected there is paid the old way while the amount it moved in stays in its account, and a later cutover on kept books answers `Repeat` for it. It also reads the sales and payment items made since the cutover, whose price keys are the ones it wrote: a payment item made since and collected there is paid the old way too, while what its buyer paid stays in its account. A sale made since and sold there becomes a payment item without `ground_item_paid_into_economy`, so a later cutover moves its amount in like any old one. A collected payment item is gone.

**Price Gun**:
The magic item `item-pricegun`. Right-click applies its selected mode to the ground item the player aims at, up to 12 blocks away: sell in Gold, Silver or Penny, lock, unlock, or showoff lock. F opens the menu for choosing the mode and price; its exact-price dialog also sets whether that price is **per stack** (the sale price as typed) or **per item** (multiplied by the size of each stack it hits; a shot whose total would pass 10,000,000 of the gun's unit fizzles). The sale itself always stores the total, in the gun's unit, so buyers see the total with the per-item price in brackets either way. Shift+F while aiming at a sale item copies that item's price and coin into the gun; a per-item gun copies the price of one item when the total divides evenly by the stack size, and otherwise copies the total and switches to per stack. The mode, a price for each of gold, silver and penny, and basis are stored on the gun itself (PDC keys `sneakygrounditems:pricegun_mode`, `sneakygrounditems:pricegun_price_<unit>` and `sneakygrounditems:pricegun_basis`), so handing a gun to someone hands over its settings. A gun without them starts on Gold at price 5, per stack.
_Avoid_: Lock gun (the old single-mode guns now turn into the Price Gun)

**Pop**:
A player-controlled cleanup that returns nearby unlocked normal ground items to physical item form. It never affects locked, sale, payment, or stolen items.
_Avoid_: Delete, purge
