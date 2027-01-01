# SneakyGroundItems

SneakyGroundItems manages player-placed ground items and their commerce lifecycle inside plots.

## Language

**Sale item**:
A ground item that is currently listed for sale on a plot. Each sale item occupies one slot in the plot sale-item limit.
_Avoid_: Sellable item, listed ground item

**Locked ground item**:
A normal ground item with any lock mode: temporary, permanent, or plot. Any of them can also be a **showoff lock** (the Price Gun's Showoff mode), which keeps showing the item's name as a ground-item label; unlocking or lock expiry ends it.
_Avoid_: Bound item

**Standing item**:
A ground item that stands upright on a floor, its front to whoever put it down, although its `fixed` view faces out of an item frame. Its MagicItem says so with `pdc-permanent` `grounditem_stand`: the height of that view and, optionally, its depth, in blocks at ground scale 1 (`"1.12 0.4"`), measured from the model so it touches the floor exactly. On walls and ceilings it hangs like any other item. While its coin, stolen-item notice or sold-out sign is shown, that lies flat on the same spot. The setting is read again whenever the item loads, so copies put down earlier stand up too.
_Avoid_: Upright item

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
The action that lists a normal ground item for sale or reprices an existing sale item, with the Price Gun (in coin) or the Banker Price Gun (in winnings). A coin price never replaces a **winnings price**: the Price Gun refuses to reprice a banker's sale, so it never quietly becomes a coin sale. Payment and stolen items are never valid sell targets.
_Avoid_: Reprice as a separate action

**Take off sale**:
The Price Gun's Unlock or Showoff mode on a sale item. Unlock makes it a normal, unlocked ground item, which anyone may pick up like any other; Showoff makes it a showoff-locked one. The price and everything else of the sale goes (`clearCommerceData`), and the stack is shown at its full size again. Only members of the plot it stands on may do it, the same people who may reprice a sale or take a sale item for free; staff who are not members may not. It works on a **winnings price** too, because the members may already take that item back and no coin price takes its place. It uses the purchase's resolution guard, so an item is either sold or taken off sale, never both. Lock mode does nothing to a sale item ("is already bound in place"), and payment items, stolen items and sold-out signs are never taken off sale.
_Avoid_: Unsell, cancel sale

**Price**:
A count of one coin, as the seller set it: `ground_item_currency` (the unit's id: `penny`, `silver` or `gold`) and `ground_item_price` (the count), written the same way before the economy and since. Everything a player sees reads in that coin and count (`100 Penny`, never turned into `2 Silver`). The money it stands for is worked out when it is needed (to charge, to pay out), as the count times the value of its unit in SneakyEconomy's coin currency at that moment. Reading a price never writes it. One in diamond or mythril, written before the economy, which the economy does not know, stays in the world without a label, cannot be bought or collected, and is logged once per server run. A price stops at 10,000,000 of the unit it is set in. The other kind of price is a **winnings price**.

**Winnings price**:
A price in gold of a winnings account, set with the Banker Price Gun (SneakyEconomy statement 101): the pony winnings (`sneakyhorses:winnings`), read as **Princess Dollars**, or the casino winnings (`sneakycasino:winnings`), read as **Space Vegas Dollars**, after the notes that are cash of them (`10k Princess Dollars`). Written in the same two keys, with the account's type id as `ground_item_currency` and the count of gold as `ground_item_price`. Buying it is one charge of the price into `sneakygrounditems:buy` that takes only the buyer's account of that type (SneakyEconomy has the notes of it they carry pay first), never cash, wallet or bank; it does not count toward the daily limit on cashing winnings. A special note (any of Princess, Space Vegas, Lacka and Radical Dollars, Mice Bucks) is never sold for winnings, so nobody turns the winnings on their paystub into notes: the Banker Price Gun refuses it, and one listed before this rule cannot be bought, only taken back. For coin it sells like any item. A buyer who has too little is told that their winnings and notes don't cover it, then the economy's shortfall text. Where no plugin registered the account type (SneakyCasino does not run on Live), it cannot be bought, and the buyer is told so. The sale's payment item is that many gold and keeps the winnings price, so a restock, a relisted sold-out sign and a restored stolen item go back up in winnings. Shift+F with the Price Gun does not copy it.
_Avoid_: Dollar price, note price
**Payment item**:
What a sale item becomes when someone buys it. It keeps the sale's coin and count, shows that coin, and says `100 Penny`; for a **winnings price** it shows the gold coin, says `10k Gold` and pays out that many gold; that price is the plugin's own number, not an economy account, and between the purchase and the collection the money exists only as that price. Buying is one charge of the price into the world account `sneakygrounditems:buy`: carried cash first, then the wallet of the character the buyer wears, never the bank; or a payer of the economy pays it in the buyer's place (SneakyEconomy statement 102), told that a "Player shop" sells the item. When the charge went through, the display becomes the payment item and the item goes into the buyer's inventory; what does not fit drops at their feet. Too little money, no character or the economy refusing: nothing is handed over, and the buyer is told. Any plot member collects it: its price is paid from the world account `sneakygrounditems:collect` into the wallet of the character they wear, and only then does the payment item go (and, when the plot has room and the collector carries the same item, that item goes back up for sale in its place). No character or the economy refusing: the payment item stays, the collector is told, and it is logged. Paying and removing happen in one call on the server thread under the display's resolution guard, so a payment item is never paid twice in a server run. A payment item from before the economy and one since are the same thing. Plot members take sale items for free.

**Restocked sale item**:
A sale item that was put back up for sale in place of its own collected payment item, from the collector's inventory or Bag of Holding, or relisted from a sold-out sign (PDC flag `ground_item_restocked`). Repricing keeps the flag; it carries over to the payment item when it sells. Taking an item off sale, so that it is a normal ground item again, clears the flag with the rest of its commerce data (`clearCommerceData`). A put-back listing is marked for sale and restocked in the same tick it is placed, before anything is taken from the player, so the stock never lies there as an unlocked normal ground item. A sale item that was never restocked is a one-time sale: when it sells and its payment item is collected with nothing to restock it, it is just gone.

**Sold-out sign**:
What the payment item of a restocked sale item becomes when it is collected and cannot be restocked (the collector carries too few of the item, the plot is at its sale-item limit, or putting it back up fails); the collector is told whether the plot limit or their stock was the reason): state `sold_out`, the look `lom:sold_out_sign` (a small white sign reading SOLD OUT in red), and the sold item's id, amount and price (coin or **winnings price**) kept from the payment item. The money is paid out as for any payment item; the sign is never paid out again: the state becomes `sold_out` before anything else changes, and a paid display that did not become a sign, for whatever reason, is removed. A sign in a coin the economy does not know is taken down when clicked, and the player is told so. It has no label, is not for sale, takes no sale slot, cannot be priced, locked, popped or stolen. A plot member who clicks it while carrying the item puts the same listing back up for its old price (when the plot has room); shift-clicking it with an empty hand takes it down. Anyone else gets the smoke. The old jar reads `sold_out` as a normal ground item, so on a rollback a sign can be picked up as a rabbit foot showing the sign.
_Avoid_: Restock sign, out-of-stock item

**Rollback**:
The old plugin jar reads the same two price keys and the same payment items, so nothing is moved or rewritten either way. A payment item sold under this jar and collected under the old one raises the collector's bank variable by its price, as the old jar does; what the buyer paid stays in `world/sneakygrounditems:buy`. A payment item sold under the old jar and collected under this one pays its price into the collector's wallet from `world/sneakygrounditems:collect`. Either way it is paid once and then gone. A jar without the Banker Price Gun reads a **winnings price** as a coin it does not know: the sale has no label and cannot be bought, its payment item cannot be collected (both stay, and are logged), and clicking its sold-out sign takes the sign down. It never sells or pays one out as coin; only a plot member who reprices it with that jar's Price Gun turns it into a coin sale.

**Price Gun**:
The magic item `item-pricegun`. Right-click applies its selected mode to the ground item the player aims at, up to 12 blocks away: sell in Gold, Silver or Penny, lock, unlock, or showoff lock (the last two also **take a sale item off sale**). F opens the menu for choosing the mode and price; its exact-price dialog also sets whether that price is **per stack** (the sale price as typed) or **per item** (multiplied by the size of each stack it hits; a shot whose total would pass 10,000,000 of the gun's unit fizzles). The sale itself always stores the total, in the gun's unit, so buyers see the total with the per-item price in brackets either way. Shift+F while aiming at a sale item copies that item's price and coin into the gun; a per-item gun copies the price of one item when the total divides evenly by the stack size, and otherwise copies the total and switches to per stack. The mode, a price for each of gold, silver and penny, and basis are stored on the gun itself (PDC keys `sneakygrounditems:pricegun_mode`, `sneakygrounditems:pricegun_price_<unit>` and `sneakygrounditems:pricegun_basis`), so handing a gun to someone hands over its settings. A gun without them starts on Gold at price 5, per stack.
_Avoid_: Lock gun (the old single-mode guns now turn into the Price Gun)

**Banker Price Gun**:
The magic item `item-pricegun-banker`, which staff hand out to bankers: it sells for winnings (SneakyEconomy statement 101). Anyone holding it uses it under the Price Gun's plot rules. Right-click puts the ground item aimed at, up to 12 blocks away, up for sale at a **winnings price** (or reprices a sale, coin or winnings); it has no lock modes. F opens its menu, a dialog for the winnings account (Princess Dollars or Space Vegas Dollars), the price in gold of it, and per stack or per item, as on the Price Gun. Shift+F while aiming at a sale in winnings copies its account and price, the way the Price Gun copies. The settings are stored on the gun (`sneakygrounditems:pricegun_banker_account`, `sneakygrounditems:pricegun_banker_price` and `sneakygrounditems:pricegun_basis`); a gun without them sells for 5 Princess Dollars per stack. Its look is the Price Gun's model in another colour (`lom:price_gun_banker`).
_Avoid_: Winnings gun, banker gun mode

**Pop**:
A player-controlled cleanup that returns nearby unlocked normal ground items to physical item form. It never affects locked, sale, payment, or stolen items.
_Avoid_: Delete, purge
