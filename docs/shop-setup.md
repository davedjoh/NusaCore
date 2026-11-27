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

## The shipped price table

Unit price in Scrip. "Stack" is what one sale of 64 units pays, which is about 69% of `64 x unit price` because of
the bulk drop.

| Item | Unit | Stack | Why that number |
|---|---:|---:|---|
| wheat, carrot, potato, beetroot, sugar cane, melon slice, sweet berries, cobblestone | 1 | 43 | The cheapest price the arithmetic allows. A unit is worth under a minute of farming, so anything higher makes a farm a money printer. |
| feather | 1 | 43 | Plentiful from any chicken pen. |
| pumpkin, glow berries, nether wart | 2 | 87 | Needs a crop cycle or a Nether trip rather than plain harvesting. |
| every log (oak, spruce, birch, jungle, acacia, dark oak, mangrove, cherry) | 2 | 87 | A tree run gives a stack in a couple of minutes, and wood is also the main building block, so it should not out-earn mining. |
| string, bone, ink sac, rabbit hide | 2 | 87 | Common mob drops. |
| redstone | 2 | 87 | Drops several per ore block. |
| gunpowder, slime ball, honeycomb, coal, copper ingot, amethyst shard | 3 | 131 | A mining or mob-farm session, not a garden. |
| leather, lapis lazuli | 4 | 175 | Needs a cow pen or a specific ore. |
| phantom membrane | 6 | 263 | Night-only, and the drop is not guaranteed. |
| iron ingot, blaze rod | 8 | 351 | Iron is the first metal worth mining in volume; a blaze rod costs a Nether fortress trip. |
| ender pearl | 10 | 439 | Enderman kills or a warped-forest barter chain. |
| gold ingot | 14 | 614 | Rarer than iron in the Overworld, and wanted by piglin trades. |
| diamond, emerald | 25 | 1097 | A good hour of mining yields a handful, not a stack. |

Three things a server owner should know before treating this as balanced:

- **The rounding is done once per sale, not per unit.** The first version floored every unit at one Scrip, which turned
  the 40% floor into a 100% floor for a one-Scrip item: a stack of wheat paid 64 however much was dumped, and farming
  out-earned mining without limit. `ShopPricing.quote` now sums each unit's percentage and divides once at the end, so
  a wheat stack pays 43 and two stacks 69. A sale that rounds to zero is refused (`SHOP_TOO_SMALL`) instead of taking
  the items for nothing.
- **The threshold is per sale, so selling sixteen at a time is never penalised.** The penalty only rises for units above
  `bulkThreshold` *in one sale*, so a player who sells exactly sixteen, repeatedly, pays full price forever. That is the
  remaining hole in the bulk rule, and it is a design question rather than arithmetic: closing it needs either a
  fractional Scrip, a units-sold counter with a window, or a price level that makes the loop unattractive. The item
  prices above are set assuming a player does dump whole stacks; a patient player can still beat them.
- **Cobblestone is included on purpose.** It is the first thing a new player sells, and a shop that refuses the starter
  item reads as broken. If the ledger shows stone dominating, remove that one line.

Only items with a price can leave an inventory, and that is the safety rule: nothing is bought unless an administrator
priced it, either by name in `prices` or by setting `defaultPrice`. A default price therefore changes the rule from
"only what I listed" to "everything, at the floor" — which is what makes a shop that never refuses junk. The trade-off
is real and worth stating: at a default of 1, an enchanted sword and a block of dirt both pay 1, and a recipe that turns
one item into several can pay more than its input (a log is 2 Scrip, its four planks are 4). Name the items you care
about in `prices`; the default is a floor, never a valuation. Every id above was checked against the 1.21.1
language file, so none is a silent typo; the loader does not check ids against the item registry, and an unknown id is
simply never matched.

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
| `/shop prices` | `nusacore.shop.sell` | lists the first 12 prices in chat, from anywhere |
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
