# Shop and the selling NPC

A shop keeper buys approved items from a player for Scrip. It never sells, trades items, or holds stock. It pays for
goods on the active catalog, subject to the GQ-080 policy below.

## Configuration

`config/nusacore-shop.json`, loaded at startup. The [admin catalog](#admin-catalog) can save changes to `prices` while
the server runs; manual file changes and bulk-rule changes still require a restart.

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

**Right-click a keeper to sell.** The mod uses vanilla interaction reach. No chat command opens the selling screen
or sells items. Without a keeper, players can read prices but cannot sell. Use `/shop npc spawn` to place one.

## The seller's counter

The approved Penjual design uses the book's leather and parchment colours, but has its own layout. The left side
shows `Baki jual` (9×2) above `Tas kamu` (9×4). The right side keeps the selected item's quote, the bulk notice,
and the total beside the sale controls. The result has a fixed strip below both columns. The book in `/menu` is unchanged.

| Gesture | What it does |
|---|---|
| click a bag stack | stage the displayed amount |
| Shift + click a bag stack | stage all of that type in the bag, up to the existing per-type limit |
| click a staged slot | return that whole type to the bag view |
| hover or focus a slot | see the name and the unit price or the staged amount's quote on the receipt |
| `Jual isi baki` | submit the quoted selection; available only after the server quotes it |
| `Kosongkan` | clear the selection without selling |
| Tab, Enter/Space, Esc | focus, activate, or close the screen |

One slot represents one staged item type. The bag view subtracts only the staged counts; the actual inventory still
holds them until the server processes the sale. Items the keeper does not buy are dimmed and marked `×` and cannot be
staged. Nothing scrolls. The compact layout stacks the sale buttons and leaves both grids intact at 320×240 GUI units.
Below the supported size the screen asks the player to enlarge the window instead of hiding clickable slots.

The receipt displays the server's preview, not a client calculation. It waits for a quote matching the current item
types and amounts, then shows the total with any bulk reduction included. The server still validates the sale against
the live inventory and prices. With the same inputs the quote and the payout agree; the result strip reports the
actual outcome. While a sale is pending, the staged selection cannot change or be submitted again.

One `Jual isi baki` submits up to 18 lines in staging order. The server commits them individually and can report a
partial sale. If it cannot confirm the outcome, use `/scrip` to check the balance before trying again.

## Admin catalog

The 0.4.2 development build adds `/shop admin` for staff with `nusacore.shop.catalog`. Install that build on the
server and on the admin's client. The book is separate from the player's selling screen and edits the same catalog
for **all** Penjual NPCs. Search by item name or registry ID. The list uses fixed pages; at 320×240 GUI units the list
and the item editor take turns on the screen.

- Select an item and enter its new base price in whole Scrip per unit. `Simpan harga` changes only that price.
- `Tambah item` opens a source popup. `Pilih dari daftar` shows registered GQ-080 items that are not currently
  priced; it is empty once all 12 approved items are active. `Item di tangan` reads the item in the admin's main hand:
  any registered item, vanilla or modded, can be added this way, and an item that is already priced opens its price
  ticket instead. The popup always shows the item's icon and name, so nothing is added from text alone. The server
  reads the main hand itself; the client never asserts what is held.
- `Keluarkan item` asks for confirmation. It removes the price, not the player's items or their accumulated bulk
  penalty. An empty catalog with explicit `"prices": {}` buys nothing and can still be edited.

The server checks the permission on every edit, rejects requests against an old catalog revision, and serializes
writes. It replaces the `prices` object in `config/nusacore-shop.json` using an atomic file move before publishing
the catalog to buyers. Other config keys are preserved. If the file cannot be written, the live catalog stays put;
if a manual edit is detected, the editor asks for a restart instead of overwriting it. Don't edit the file manually
while using the GUI. The editor requires `defaultPrice` to be zero or absent. It can add an approved roster item, or
any registered item the admin is holding; an item that already has a price can be updated or removed without holding
it, and a priced entry the server no longer registers can only be removed. No currency schema migration, permission
grant, or bulk parameter change is performed by installing the mod.

The seller gets a new quote when a staged item's base price changes. A stale quote is refused before taking goods.
A batch that the server already accepted keeps its base prices until it finishes. Shop wire layouts for the selling
screen are unchanged; the editor uses its own channels, `nusacore:shop_admin_v1` and `nusacore:shop_admin_request_v1`.

## Commands and permissions

| Command | Node | What it does |
|---|---|---|
| `/shop` | `nusacore.shop.sell` | says that selling happens at the keeper |
| `/shop prices` | `nusacore.shop.sell` | lists the first 12 prices in chat, from anywhere. The shipped table has exactly 12 entries, so on this server it lists all of them |
| `/shop quote <item> <jumlah>` | `nusacore.shop.sell` | estimates one sale in chat, using the seller's own penalty; it never takes items or writes anything |
| `/shop admin` | `nusacore.shop.catalog` | opens the editor for the shared catalog |
| `/shop admin undo` | `nusacore.shop.catalog` | previews the last committed catalog change and its inverse |
| `/shop admin undo confirm` | `nusacore.shop.catalog` | saves that inverse, if the catalog has not changed since the preview |
| `/shop npc spawn` | `nusacore.shop.admin` | places a keeper |
| `/shop npc remove` | `nusacore.shop.admin` | removes keepers within 8 blocks |

These nodes are denied by default. NPC placement, catalog edits, and selling are separate grants.

## Quote from chat

`/shop quote minecraft:diamond 20` answers what that sale would pay right now, without a keeper and without the
screen. It runs the same quote path as the counter: the seller's own bulk penalty, the marginal unit curve, and the
single rounding at the end. It reads only — no items leave the inventory, no wallet or ledger row is written, the
penalty does not move, and the catalog is untouched. Selling still happens only at the keeper, so the quote is an
estimate, not a reservation.

Two refusals are deliberately different. An item the shop does not buy is named as such. An item it does buy whose
quote rounds down to zero is reported as a number that would be refused, because that is a valid price and a real
limit rather than a missing entry. The argument takes the same registry id the counter uses, and tab completion
offers only the items this shop currently buys.

## Undo the last catalog change

`/shop admin undo` prints the newest committed change of the current server run and what its inverse would do;
`/shop admin undo confirm` saves it. The confirmation is bound to the admin who read the preview and to the exact
catalog revision, so any newer edit — by the same admin or another — turns it into a stale refusal instead of
undoing the wrong change. Permission is checked again when confirming, and the write waits while another save is in
flight.

One slot, no history and no redo: the slot is cleared after a successful undo and when the server stops. The inverse
follows the editor's own rules: an added item is removed, a repriced item returns to its previous base price, and a
removed item is priced again. A removed entry is only restored if it is on the GQ-080 roster; an item that was only
ever added from the main hand does not come back through undo. The result goes through the same atomic config rewrite
as an editor save, so it survives a restart, and it touches no wallet, ledger row, item, bulk penalty, or reward — it
changes prices only. Open editors and seller quotes refresh through the existing catalog-changed path.

## What this slice does not do

- **The shop does not sell.** Buying needs a stock model, and no decision covers whether the shop is finite or
  unlimited.
- **No player shops or auction.** GQ-060 settles that an auction has no fee, but the market itself is later work.
- **No guild treasury, GP spending, or referral payout.** Those are still open (GQ-016, GQ-020).
- **A vanilla client cannot sell.** Selling lives in the NusaCore screen, which needs the client mod; the server says
  so instead of failing silently. There is no chat fallback, by design: selling is the keeper's right click.
- **No dragging.** Clicking the tray or bag changes the selection. It cannot drop a stack into the world.

## Verification

The arithmetic and the transaction are covered by unit tests (`ShopPricingTest`, `ShopServiceTest`,
`SqliteShopRepositoryTest`): the exact figures above, the floor, recovery by the hour, per-seller isolation, a retried
sale not paying twice, and a write that fails mid-flight being reported as unknown rather than refunded.

The 0.4.1 build passed 787 tests. A local Fabric 1.21.1 client and dedicated server with LuckPerms exercised the NPC
interaction, keyboard staging and sale, rejected bread, and the full counter at 640×360 and 320×240 GUI units. The
server quoted and paid 591 Scrip for 20 diamonds and 12 raw iron. After shutdown, SQLite held exactly the two sale
rows and the balance of 1,071 Scrip from a starting 480. Production feature acceptance and the hour-long recovery
check remain untested.

`ShopScreen` draws its own dimmed backdrop. In Minecraft 1.21.1, `Screen.render` calls `renderBackground` before its
widgets, so letting the default blur run there would blur the already-drawn receipt and leave only the slots and buttons
sharp. The override keeps that blur off the counter without changing the global client setting.
