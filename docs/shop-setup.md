# Shop and the selling NPC

A shop keeper buys items from a player for Scrip. It never sells, never trades items, and never holds a stock: it is a
sink for farmed goods and a source of the currency the rest of the server charges for. That one direction is deliberate
— the first version of the economy has to have a way to earn Scrip before it can have a way to spend it.

## Configuration

`config/nusacore-shop.json`, read once at server start:

| Key | Meaning |
|---|---|
| `bulkThreshold` | units of one item in a single sale still paid at the normal price |
| `bulkDropPercentPerUnit` | how far the price falls for each unit above the threshold |
| `bulkFloorPercent` | the lowest the price may fall to, as a percentage of normal |
| `bulkRecoveryPercentPerHour` | how fast the penalty fades, in points per hour of real time |
| `prices` | registry id to unit price. These win over the default. |
| `defaultPrice` | what an item not named in `prices` pays. `0` or absent means the shop buys only the named items. |

The bulk parameters 16 / 2 / 40 / 1 are the values agreed in GQ-074. The item prices are this server's own table, set
on 2026-11-24 against the GQ-075 anchor (about 300 Scrip per hour of normal play from quests and selling together); the
reasoning per tier is below. A missing key disables the shop and the log names which one; no price is ever guessed.

## The rule behind the table

**An item is bought only when its supply is bounded by the world, not by player time.**

Mining and structure loot pass: an ore block is finite per chunk and nothing regenerates it, so a diamond in the wallet
represents a trip somebody actually made. Farms fail: an iron golem farm, a raid farm or a gold farm produces while the
player is asleep, so paying for it pays for being absent. That is the whole difference, and it is the rule every entry
below is checked against.

The arithmetic is why a price tweak cannot substitute for the rule. Income is `price x units per hour`, and the anchor
in GQ-075 is 300 Scrip per hour:

| Farm | Measured rate (Minecraft Wiki) | Price to stay at 300/hour |
|---|---:|---:|
| Gold farm, Looting III, 600 gold blocks/hour | 5,400 ingots/hour | 0.06 Scrip |
| Gold farm, best known, 1,600 blocks/hour | 14,400 ingots/hour | 0.02 Scrip |
| Iron golem farm | 240-400 ingots/hour | 0.75-1.25 Scrip |
| Cobblestone generator | 3,000+ /hour | 0.10 Scrip |
| Sugar cane or wheat | 1,000-2,000 /hour | 0.15-0.30 Scrip |

Every one of those sits below 1. Scrip is an integer and GQ-079 settled that it stays one, so for any item a player can
farm above roughly 300 units per hour the only integer price that preserves the anchor is **zero**. Lowering the price
cannot fix this and neither can the 40% floor: 40% of an unbounded income is still unbounded. The item has to leave the
list.

### The raw form, not the processed one

This is the mechanism that makes the rule enforceable without any new code, and it is not a trick — it is how the game
already distributes drops:

| Farm | What it actually drops | Bought instead |
|---|---|---|
| Iron golem | `iron_ingot` | `raw_iron` (mining only) |
| Zombified piglin | `gold_ingot` | `raw_gold` (mining only) |
| Drowned | `copper_ingot` | `raw_copper` (mining only) |
| Raid, evoker, vindicator | `emerald` | nothing — emerald is not bought at all |
| Witch | `redstone` | nothing — see the caveat below |

Verified against the 1.21.1 entity loot tables, not from memory: `raw_iron`, `raw_gold` and `raw_copper` appear in
**block** loot tables only. No mob, chest, pot or archaeology table produces them. Paying the raw form therefore pays
mining and nothing else, which is exactly the intent.

## The shipped price table

Unit price in Scrip. "Stack" is what one sale of 64 units pays: about 69% of `64 x unit price` because of the bulk
drop.

| Item | Unit | Stack | Why that number |
|---|---:|---:|---|
| `ancient_debris` | 150 | 6,585 | The rarest block in the game: Nether-only, blast resistant, gated behind beds or TNT. |
| `echo_shard` | 250 | 10,975 | Ancient City only. The Deep Dark has no farm, and the shard gates sculk-sensor crafting. |
| `heart_of_the_sea` | 300 | 13,170 | Buried treasure only. One per chest, chests never respawn, and it gates the conduit. |
| `sponge` | 100 | 4,390 | Ocean monument only, and the monument does not regenerate. Wet sponge also drops from guardians, which is why it is not higher. |
| `diamond` | 25 | 1,097 | Unchanged. Mined, never mob-dropped. Loot-chest diamonds exist but chests do not respawn. |
| `raw_gold` | 14 | 614 | Unchanged. The gold *farm* drops ingots, which are refused, so this price reaches mining only. |
| `raw_iron` | 8 | 351 | Unchanged. The iron *farm* drops ingots, which are refused. |
| `raw_copper` | 3 | 131 | Unchanged. Drowned drop ingots, which are refused. |
| `quartz` | 3 | 131 | Nether mining only. No farm produces quartz in quantity. |
| `lapis_lazuli` | 4 | 175 | Unchanged. No mob drops it in 1.21.1; the only non-block source is the cleric's hero gift, which needs a raid. |
| `coal` | 3 | 131 | Unchanged. Wither skeletons and loot chests also drop it, but neither is farmable at the rates the metal farms reach. |
| `redstone` | 2 | 87 | Kept deliberately, and the one entry with a real caveat. A single witch hut yields roughly 150 per hour, so its ceiling is about the anchor. A four-hut farm would break that; remove this line if one appears. |

Removed from the previous table, with the reason each fails the rule:

| Removed | Why |
|---|---|
| `emerald` | Vindicators and evokers drop it during raids, and ocean-ruin archaeology produces it. A raid farm makes it unbounded. |
| `amethyst_shard` | Amethyst clusters regrow, so the supply is time-bounded rather than world-bounded. |
| every log | A tree run is minutes, and TreeChop turns one axe swing into a whole tree. |
| `cobblestone` | Lava plus water is an unlimited generator. |
| every crop | Wheat, carrot, potato, beetroot, sugar cane, melon, berries and pumpkin are all pure time. |
| `string`, `bone`, `gunpowder`, `leather`, `feather`, `ink_sac`, `slime_ball`, `honeycomb` | Mob-farm drops. |
| `iron_ingot`, `gold_ingot`, `copper_ingot` | Golem, zombified piglin and drowned farms. The raw forms are bought instead. |
| `blaze_rod`, `ender_pearl`, `phantom_membrane`, `nether_wart` | Mob drops, all of them. |

Cobblestone deserves its own note because it was previously included on purpose, as "the first thing a new player
sells". That reasoning no longer holds: a cobblestone generator is the cheapest unbounded income in the game, and the
first thing a new player should sell is the coal they mined on the way to iron.

Three things a server owner should know before treating this as balanced:

- **The rounding is done once per sale, not per unit.** The first version floored every unit at one Scrip, which turned
  the 40% floor into a 100% floor for a one-Scrip item: a stack of wheat paid 64 however much was dumped, and farming
  out-earned mining without limit. `ShopPricing.quote` now sums each unit's percentage and divides once at the end. A
  sale that rounds to zero is refused (`SHOP_TOO_SMALL`) instead of taking the items for nothing.
- **The threshold is per sale, so selling sixteen at a time is never penalised.** The penalty only rises for units above
  `bulkThreshold` *in one sale*, so a player who sells exactly sixteen, repeatedly, pays full price forever. The table
  above is deliberately built so this hole does not matter: every item on it is bounded by the world rather than by
  time, so a player who grinds the same ore vein sixteen at a time is still limited by how fast they can find ore. The
  hole would only be exploitable on a farmed item, and no farmed item is on the list.
- **There is no default price, and that is load-bearing.** `defaultPrice` is `0`, so an item that is not named is
  refused. Setting it to `1` would turn this table back into "everything at one Scrip": an elytra, a netherite ingot and
  a block of dirt would all pay the same, and a recipe that turns one item into several would pay more than its input.
  `ShopTableTest` asserts that no default is configured and that every farm output is refused.

`ShopCatalog.unknownIds` runs once at startup against the frozen item registry, and the loader logs a warning naming any
priced id that no item is registered under. The shop still starts: one stale line after a mod removal must not disable
the whole keeper. Without that check a mistyped id would load, sit in the table and simply never match a stack, which
is the kind of silence that makes a shop owner conclude the shop is broken.

## What one sale pays

The price is marginal, not flat. The first `bulkThreshold` units are paid at the seller's current price; each unit
after that is paid 2 points less than the unit before it; nothing goes below the floor. So with the agreed numbers and
an item worth 100:

- 16 units pay 1600.
- 17 units pay 1698 — the seventeenth unit pays 98.
- 64 units pay 4390 — the tail of the stack sits on the 40% floor.

The penalty belongs to **one seller and one item** (GQ-064). Another player's wheat is unaffected, and the same
seller's oak logs are unaffected. It recovers 1 point per hour of real time from the moment of the last sale, whether
or not the seller is online, because the penalty is stored as a number plus the instant it rose and is derived on
read — there is no recovery job and nothing to schedule (GQ-070).

A sale is paid in one database transaction: the wallet credit, the ledger row (`SHOP_SALE`), and the new penalty
commit together. A retried operation id is answered from the ledger instead of paying twice.

## The keeper

`/shop npc spawn` places a villager where the staff member stands; `/shop npc remove` removes every keeper within 8
blocks. A keeper is a vanilla villager with the tag `nusacore_shop_keeper`, no AI, invulnerable, silent, named
`Penjual`, and no trades. It is not a new entity type and needs no client mod to be seen: a vanilla client sees a
villager standing there.

Right-clicking one opens the NusaCore shop and cancels vanilla's trade screen, so Scrip stays the only currency in the
shop. The tag lives in the entity's own NBT, so a keeper survives a restart and a chunk unload with no extra table.

**The right click is the only way in.** The mod adds no radius of its own: how close a player must be is vanilla's own
interaction reach, the same one that decides whether any villager can be clicked. Chat cannot open the shop and cannot
sell — `/shop` only answers where the shop is, and the sale itself is accepted only from an open menu session, which
nothing but a right click creates. With no keeper in the world, nothing can be sold at all, so `/shop npc spawn` is
not decoration — it is the shop. `/shop prices` stays open from anywhere, because reading prices is not trading.

## The screen

The screen is a chest, not a price list. A staging box of 18 slots (9×2) sits above the player's bag (9×4), one slot
per item type, so a stack and a double chest of cobblestone both take one slot.

| Gesture | What it does |
|---|---|
| click a bag stack | stage that stack |
| shift-click a bag stack | stage every stack of that type in the bag |
| click a staged slot | send that whole type back to the bag |
| hover | item name, what one unit pays now, and for a staged type what the box would pay for it |
| `Jual semua` | sell exactly what the box holds |
| `Kosongkan` | empty the box without selling |

Nothing scrolls. The layout keeps both grids whole at every window size by stepping the slot size down from 18 to 12
and, only if that still does not fit, placing the two grids side by side; `ShopLayoutTest` walks six viewports and fails
if any region leaves the panel. Feedback is written into the strip under the box, never appended to a list, so a
message never pushes the box out of view.

The number under the box is the server's. The screen sends the staged types and amounts in a preview request, the
server prices them with the same `ShopService.quote` the sale uses, and the reply carries each type's pay plus the
total. The screen therefore multiplies nothing, and the figure a player reads before clicking is the figure the sale
pays — `ShopServiceTest.theBoxTotalAndTheSaleAgreeBecauseBothComeFromTheSameQuote` is the assertion behind that claim.
A type the keeper does not buy is dimmed, refuses to stage, and says so.

One `Jual semua` is one request carrying up to 18 lines, sold one line at a time in the order they were staged. A line
that fails leaves the later lines untouched and is named in the result; a line whose write is unknown is reported as
unknown, and its items are not handed back, because the Scrip may already be in the wallet.

## Commands and permissions

| Command | Node | What it does |
|---|---|---|
| `/shop` | `nusacore.shop.sell` | says that selling happens at the keeper |
| `/shop prices` | `nusacore.shop.sell` | lists the first 12 prices in chat, from anywhere. The shipped table has exactly 12 entries, so on this server it lists all of them |
| `/shop npc spawn` | `nusacore.shop.admin` | places a keeper |
| `/shop npc remove` | `nusacore.shop.admin` | removes keepers within 8 blocks |

Both nodes are denied by default. `nusacore.shop.admin` grants no sale of its own; a staff member who needs to test a
sale also needs `nusacore.shop.sell`.

## What this slice does not do

- **The shop does not sell.** Buying needs a stock model, and no decision covers whether the shop is finite or
  unlimited.
- **No player shops or auction.** GQ-060 settles that an auction has no fee, but the market itself is later work.
- **No guild treasury, GP spending, or referral payout.** Those are still open (GQ-016, GQ-020).
- **A vanilla client cannot sell.** Selling lives in the NusaCore screen, which needs the client mod; the server says
  so instead of failing silently. There is no chat fallback, by design: selling is the keeper's right click.
- **Nothing scrolls, and nothing is dragged.** The staging box and the bag are always whole; on a window too short for
  vanilla-sized slots the layout steps the slot size down, and only then puts the two grids side by side. Moving items
  is a click, not a drag, so a mis-drop cannot lose a stack into the world.

## Verification

The arithmetic and the transaction are covered by unit tests (`ShopPricingTest`, `ShopServiceTest`,
`SqliteShopRepositoryTest`): the exact figures above, the floor, recovery by the hour, per-seller isolation, a retried
sale not paying twice, and a write that fails mid-flight being reported as unknown rather than refunded.

What only a real client can show — that the screen opens on a right click, that a row sells what it says, that the
price on the row drops after a bulk sale and climbs back an hour later — is on the two-player checklist in the
`README`.
