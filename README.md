# SneakyGroundItems

Items that players put down in the world: locking them, selling them on plots, and stealing from those sales. The terms
and the rules behind them are in [CONTEXT.md](CONTEXT.md) and [GLOSSARY.md](GLOSSARY.md).

## The admins' record

A theft is reported with SneakyUtils' `ChronicleEvent` (needs SneakyUtils `2026.11.27-07ba26b73cd3` or newer on the
server), and SneakyChronicle stores it where that plugin runs. The type id is a contract for the record's readers: never
rename it or change what its things and details mean.

| Type | When | Actor | Target | Thing | Details |
|--|--|--|--|--|--|
| `sneakygrounditems.item_stolen` | `/grounditem steal` took a sale item (`GroundItemTheftService.stealGroundItem`) | the thief | whoever put the item down, by account (the item knows only their Minecraft name, so the record shows the character they play at the time of the theft, not the one who put it down, and none if they're offline); left out when the server doesn't know that name any more | `item`: the stolen item's SneakyItems id | `amount` |

- The place is where the item stood. Only sale items made from a SneakyItems definition can be stolen, so there is
  always an item id.
- Ordinary pickups, sales, refused thefts and putting a stolen item back aren't reported.
- **Next to SneakyCrime:** a theft also casts the MagicSpells spell `item-goo-shopliftcost`, which SneakyCrime records as
  `sneakycrime.crime_committed` with `crime` `shoplifting`, without the item or its owner. Where that spell is loaded, one
  theft has both rows, and this one says what was taken from whom. The spell, and the goo that ran `/grounditem steal`,
  are switched off in MagicSpells-Data since 2026-11-20.
