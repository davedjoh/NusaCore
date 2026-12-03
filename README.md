# NusaCore

NusaCore is a client and server mod for **Minecraft Java Edition 1.21.1 on Fabric**. Players install the modpack. The server is authoritative; clients render approved state and send validated requests.

Implemented code: the bootstrap lifecycle, `/lobby`, persistent chunk claims, nearby claim outlines and stick inspection, the Vanilla+ `/menu` screen with land actions, the NusaCore sidebar HUD, the phase-one Scrip wallet/ledger with `/scrip` balance and online-player admin grant, player-to-player Scrip with `/pay` and the Profil page, guild core with `/guild`, the quest engine with `/quest` and shipped quest content from `config/nusacore-quests.json`, the Scrip shop with its keeper NPC, tax collection with `/tax`, a horse revival fee, and a two-horse cap per player. The guild tree, referral rewards, company tax, and claim expiry policy remain unimplemented or deferred. Code presence is not deployment or dedicated-server acceptance.

## Command conventions

Every command argument whose accepted values are a known, finite set **must** suggest them, so a player never has to remember an enum name, a guild name, a quest title, or a player's exact spelling. The providers live in `server/command/Suggestions`; a new command that takes an enumerated value, a player name, or an entity created by an earlier command is expected to use them and to cover it with a completion assertion.

The rule exists because a long argument chain with no completion is a command that gets typed wrong, and the failure is silent: the player re-reads help instead of playing.

## Beta launch scope

This is a claims-first beta. The launchable scope is claim protection, `/lobby`, admin `/setlobby`, `/menu`, NusaHUD, `/scrip` balance, admin Scrip grants, `/pay`, `/guild`, `/quest`, and `/tax`. Guild creation is only available once the owner sets a price and a member cap in `config/nusacore-guild.json`, tax bills nothing until `config/nusacore-tax.json` supplies a tariff, and the horse revival fee is free until `config/nusacore-revival.json` sets a price. The horse cap counts nothing until `config/nusacore-horses.json` sets a number. Player-to-player selling, dynamic pricing, market/trading, company tax, the guild tree, and referrals are **not** launch features and must be announced as coming soon.

## Scrip foundation

The Scrip wallet is an integer `long` per player, backed by the world database `data/nusacore-currency.db`. `/scrip` reads the caller's balance; `/scrip grant <player> <amount>` grants a positive amount to an online player. `/pay <player> <amount>` sends Scrip already in the wallet to another online player: it shows the receiver's profile and asks for a click before writing, and the debit and credit commit together. Permission nodes are `nusacore.currency.balance`, `nusacore.currency.admin.grant`, `nusacore.currency.pay`, and `nusacore.profile.view`; permissions default-deny, including for operators unless the permission provider grants the node. NusaHUD can display the player's own balance, but has no wallet actions. The shop, tax collection, and quests are separate modules described below. See [`docs/currency-ledger.md`](docs/currency-ledger.md) for the implementation contract and boundaries; [`docs/tax-invoice.md`](docs/tax-invoice.md) is the design brief behind the tax module.

## Guilds

`/guild` implements the guild decisions that are settled: one guild per player (GQ-018), Owner and Member only (GQ-019), owner-only kick, rename, description, transfer, and disband (GQ-012, GQ-021), a member cap from the server (GQ-024), a single global creation price paid from the founder's own wallet and recorded on the guild (GQ-017, GQ-025), and a disband refund below that recorded price (GQ-014). Members may invite. Ownership transfer and disband both require a trailing `confirm`.

The economy numbers are settled (GQ-075) but still have no code default. `config/nusacore-guild.json` supplies `creationPrice`, `renamePrice`, `descriptionPrice`, `disbandRefundPercent`, and `memberCap`; this server runs 2500 / 500 / 250 / 50% / 20. `creationPrice` and `memberCap` are the minimum for creation; the other three gate only their own command. A missing or out-of-range value disables the affected command with a message naming the setting instead of inventing a number. See [`docs/guild-setup.md`](docs/guild-setup.md).

Guilds live in the economy database next to the wallet and ledger, so a paid action is one SQLite transaction: the debit, its ledger row, the guild row, and the member row commit together or not at all. The charged price and the currency operation that paid it are stored on the guild, so a refund follows what was actually paid rather than the current configuration. The guild schema keeps its own version in `nusacore_schema`, separate from the wallet's `PRAGMA user_version`.

Not implemented here: referral rewards and qualification, officer roles, the guild tree, GP, guild quests, guild tax, and a guild treasury. Referral qualification needs guild-quest contribution (GQ-020), so no referral state machine exists yet.

## Quests

`/quest` implements the quest decisions that are settled. A quest is administrator-created data, not code (GQ-005): `/quest create` stores a definition and adding one never needs a rebuild. A definition counts one activity — a block break, an entity kill, or an administrator grant — up to a target, and pays points, Scrip, and/or items (GQ-006, GQ-008).

A **personal** quest tracks one player and may pay PP, Scrip, items, or any combination. A **guild** quest tracks the guild, must pay GP (GQ-009), and splits one fixed Scrip total and any item pool across eligible contributors by contribution (GQ-030, GQ-032). Eligibility uses a per-quest minimum contribution (GQ-033), so a player who joined one kill before completion takes nothing. `shareItems` chooses between splitting a pool and giving every eligible contributor the full entry, which is what a non-stackable item needs.

A completion pays exactly once. Progress is capped at the target, the reward is marked on the progress row, and the Scrip ledger operation id is derived from the quest, recipient, and cycle, so a retried signal or a retried command finds the existing row and changes nothing. Progress writes use `MAX` against the stored value, so a stale or retried writer can never reset a counted figure to zero.

Quests live in the economy database beside the wallet and guilds for the same reason guilds do: a completion debits nothing but credits Scrip, adds GP, marks progress, and queues items, and those must commit together or not at all. Guild membership is read from the guild tables inside the same transaction, so a membership change cannot race the progress it would authorise.

Gameplay feeds the engine through `QuestSignalRuntime`: a block break signals `BLOCK_BREAK`, a player kill signals `ENTITY_KILL`, and queued item rewards are handed out on join. Anything the server does not observe is counted with `/quest grant`, which is honest about being manual.

Not implemented here: quest cycles and resets (the cycle column exists but is always 1), quest selection or acceptance by players, the dynamic item budget of GQ-031, guild-quest GP spending, and the Quest page in `/menu` (still marked `soon`; its wire contract is [`docs/guild-quest-panels.md`](docs/guild-quest-panels.md)).

A completion goes to chat as one line naming the quest and what it paid. Progress goes to the action bar instead, at most once per player every two seconds, because a chat line per block break would bury everything else; `/quest info` is the exact count at any moment. The completion answer is the one the repository prefers, so a break that finishes one quest and only advances a second still reports the completion (GQ-010).

A fresh world ships with starter quests from `config/nusacore-quests.json`, read once at server start. Absent, the server logs the file name and ships none. Each entry has a stable `key`, and the quest id is derived from it, so restarting updates the same rows instead of duplicating them. The file is authoritative over the entries it names and nothing else: a `/quest create` quest is never deleted by it, and removing an entry from the file leaves the stored quest alone until `/quest delete` removes it. A malformed entry is disabled on its own with a log line naming it. The numbers in the shipped file are starting values, not a decision. See [`docs/quest-setup.md`](docs/quest-setup.md).

### Commands

```
/quest                                      list the definitions
/quest info                                 your progress on each quest
/quest points                               your PP and your guild's GP
/quest create <scope> <kind> <subject|any> <target> <points> <scrip> <minContribution> <title...>
/quest delete <title...>
/quest grant <player> <amount> <title...>
```

`/quest list` shows each quest as title, what the objective counts, the target, and the scope. `/quest info` repeats that per quest with your progress and the reward in the words you receive it, so a player does not have to read a document to know what to break and what it pays. A guild quest you cannot progress because you have no guild is still listed, with a line saying to join one.

A quest is referred to by its **title**, not its id, because the title is what `/quest list` showed the player. Every argument with a known value set completes: `scope` and `kind` suggest their enum names, `player` suggests online players, and the quest argument suggests the titles that exist. A title shared by two quests is refused rather than guessed, because acting on the wrong quest would delete progress or pay the wrong reward.

## Tax

`/tax` implements the tax decisions that are settled: asset tax on a claim and clan tax on a guild (GQ-061). Auction
carries no fee at all (GQ-060) and company tax is deferred (GQ-062). Transport is settled too, but as a horse revival fee rather than an invoice (GQ-072), so it has its own section below and does not appear here.

Asset tax follows the confirmed ring (GQ-065, GQ-068): most expensive within 100 m of the lobby, falling to the cheapest
point at 1 km, flat across the residential belt until the frontier at 2 or 3 km, then sharply expensive and capped. The
direction is deliberate — cheap land far out means a long walk to the trading centre — and the frontier stops the map
spreading without limit. Clan tax is a flat recurring charge paid by the owner alone, on top of the one-time creation
price (GQ-063, GQ-069).

Every price comes from `config/nusacore-tax.json` and nothing has a default; an absent or incomplete file disables
collection and the log names the missing key. The agreed values (GQ-075) are core 1000, belt 200, frontier 5000 with the
frontier at 3 km, and clan 300. The cycle is 30 days anchored to creation (GQ-051, GQ-058) and grace is
three days (GQ-059); neither is configurable. An invoice is issued when its cycle elapses with the due date at that same
instant, so a server that was stopped for a month comes back and issues an invoice that is already late rather than
handing out free grace.

Invoices live in the economy database beside the wallet, so paying one debits the wallet, writes exactly one ledger row,
and updates the invoice in a single transaction. A retried payment finds the existing ledger operation and charges
nothing. Paid tax leaves circulation entirely (GQ-052).

After grace, an unpaid asset invoice suspends its claim: everyone without `nusacore.admin.bypass` loses interaction,
including the owner and anyone trusted, while movement stays allowed (GQ-047). Settlement restores the claim
automatically (GQ-048); a partial payment does not (GQ-059). A clan in arrears is never suspended (GQ-053).

Suspension is derived from the committed invoices and the current clock rather than stored as a flag, so a server that
was stopped for a month comes back with the correct answer. An hourly sweep republishes it, which is what notices a
claim whose grace ran out with no request behind it. It reaches protection through `SuspensionRuntime` after the
financial commit; claims themselves stay in their own database, which is why that projection exists at all.

See [`docs/tax-setup.md`](docs/tax-setup.md). Not implemented here: company tax, a settled rule for cross-dimension pricing, reclaim with
outstanding debt, and guild disband with arrears.

### Commands

```
/tax                          your invoices and what you owe
/tax list                     same, explicit
/tax pay <number> <amount>    pay towards the invoice at that list position
/tax autodebit <asset|clan> <on|off>
/tax issue                    administrator: issue everything that has come due
```

The invoice number is its position in `/tax list`, and it is what completion suggests. Autodebit is per payer and per
kind, and once enabled it runs while the payer is offline (GQ-045, GQ-049); insufficient funds leave the invoice unpaid
and never create a negative balance.
## Shop and the selling NPC

A shop keeper buys items for Scrip and never sells anything, which makes it the first source of the currency the rest
of the server charges for. It is a vanilla villager tagged `nusacore_shop_keeper` — no AI, invulnerable, silent, no
trades — so a player without the client mod still sees it, and right-clicking one opens the NusaCore shop instead of a
trade screen. Place and remove them with `/shop npc spawn` and `/shop npc remove`.

Only items named in `config/nusacore-shop.json` can be sold, which is the safety rule: an unpriced item cannot leave an
inventory by accident. The price is marginal, not flat (GQ-064, GQ-070, GQ-074): the first `bulkThreshold` units pay
full price, each unit after that pays two points less, nothing goes below the floor, and the penalty belongs to that
one seller and that one item and recovers an hour at a time. A 64-unit sale of a 100-Scrip item pays 4390, not 6400.
The sale is priced as a sum of each unit's percentage and rounded once, so the floor bites on cheap goods too: a stack
of a one-Scrip item pays 43, not 64. A sale that would round to nothing is refused rather than taking the items free.

A sale is one database transaction per item type: the wallet credit, the ledger row, and the new penalty commit
together. The items are taken before the write and given back only when the answer is a definite failure — a write that
failed mid-flight keeps them out and says so, because the Scrip may already be paid.

**The screen is a chest, not a list.** Right-clicking the keeper opens a panel with a staging box (9×2) above the
player's bag (9×4). Click a stack to stage it, shift-click to stage every stack of that type, click a staged slot to
send it back; the box holds one slot per item type, so 128 cobblestone is one slot. Nothing scrolls: both grids are
always whole, and the panel steps the slot size down rather than ever hiding a row. Items the keeper does not buy are
dimmed and refuse to stage.

The amount is the player's choice. Every staged slot carries what it would pay, and the strip under the box shows the
total the server would pay plus, when one applies, which type the bulk penalty is hitting and by how much — before the
`Jual semua` button is pressed. That total comes from a preview the server prices with the same `quote` the sale uses,
so the number under the box and the number paid cannot disagree. A result is written into that strip, never appended to
a list, so the box never jumps.

**The keeper is the shop.** A player right-clicks the villager named `Penjual` and the NusaCore screen opens; there is
no command that opens it and no command that sells, because a counter you can reach from anywhere is not a counter.
How close a player must stand is vanilla's own interaction reach — the mod adds no radius of its own. With no keeper
in the world, nothing can be sold, so `/shop npc spawn` is part of installing the shop, not decoration. `/shop` only
says where the shop is, and `/shop prices` lists the first twelve prices from anywhere.

Config, permissions, the exact arithmetic, and what is deliberately absent are in
[`docs/shop-setup.md`](docs/shop-setup.md). That page also carries the shipped 40-item price table with the reasoning for
each tier: 1 Scrip for bulk farm produce up to 25 for a diamond, so one stack pays 43 to 1097.

Not implemented here: the shop does not sell, there are no player shops or auction, and no guild treasury.

## Horse revival fee

Transport is charged at one moment only: bringing a dead horse back. GQ-072 supersedes the licence idea in GQ-071 after
the installed horse mods were inspected — `icys-better-horses` already owns the whole horse lifecycle (claiming,
bonding, owner-only riding, the roster, whistle, summon, and revival), so a second ownership system on top of it was
duplication rather than a feature.

Revival is the one transport event that repeats naturally. The player already pays for it — that mod charges ten XP
levels and twenty bond — so charging Scrip at the same moment is a sink that needs no billing cycle, no suspension rule,
and no accounting for an animal that no longer exists. A recurring tax was rejected because NusaCore would own no lever
to enforce it: riding, whistle, and summon all belong to the other mod.

The fee is charged through `HorseManagementMixin`, which guards `HorseManagement.revive`. It refuses the revival when
the wallet cannot cover the price, before anything is spawned, and charges only when the mod's own call reported
success — so Scrip is never taken for a revival that failed on its own terms. The target is named as a string and every
injection uses `require = 0`, so a change in that mod costs the fee and never the server.

Fail-safe direction is deliberately the opposite of claim protection: when the price is unset, the currency service is
not ready, or the player holds `nusacore.revival.exempt`, the revival passes through untouched. A lost claim is an
inconvenience; a lost horse is property that took hours to earn.

`revivalPrice` comes from `config/nusacore-revival.json` with no default. See
[`docs/revival-setup.md`](docs/revival-setup.md).

Not implemented here: any transport charge other than revival.

## Horse cap

GQ-073 caps a player at two horses. The number is not special — it comes from `config/nusacore-horses.json` — but the
reason a cap exists at all is that the horse mod enforces none, and without one a player can tame every horse on the map
and leave them unkillable by everyone else.

The count is not NusaCore's own table. It is the horse mod's roster, read through
`HorseManagement.buildRoster(ServerPlayer)`, so the cap can never disagree with what the roster screen shows the player.
Every horse counts, including one that is dead and waiting to be revived and including a foal. Excluding dead horses
would let a player who lost a horse tame a replacement without ever paying the revival fee, which turns that fee into an
option rather than a cost.

Two acquisition paths are refused, because they are the two ways a horse becomes owned:

- **Taming** — `HorseTamingMixin` cancels at the head of `tameWithName`, before the tamed flag and the owner are written,
  so a refused taming leaves the animal wild and tameable later. The refusal is deliberately not in `setOwnerUUID`:
  cancelling there would leave a horse marked tamed with no owner, a state the player cannot recover from. The mixin's
  priority places it after the horse mod's own creative-taming injection, so creative mode does not walk around the cap.
- **Breeding** — `AnimalBreedingMixin` cancels at the head of `spawnChildFromBreeding`, before the foal exists, and
  resets both parents' love so they do not retry every tick. Every player whose count would grow is checked: the love
  cause of either parent, and the owner of either parent read through `bh_getOwner`. An offline owner is skipped rather
  than guessed at.

Fail-open, like the revival fee and unlike claim protection: no configured number, an unreadable roster, or
`nusacore.horse.exempt` lets the action through. The startup log states which of those happened.

`maxHorses` comes from `config/nusacore-horses.json` with no default. See
[`docs/horse-cap-setup.md`](docs/horse-cap-setup.md).

Not implemented here: a stable or a shared-horse mechanic, and a cap that can be exceeded only by an offline owner's
horses being bred by somebody else — that owner is not online to be told why, so the breeding proceeds.

## NusaHUD sidebar

NusaHUD is part of NusaCore, not a separate mod or JAR. Its [client renderer](src/client/java/com/dave/nusacore/client/NusaSidebarRenderer.java) draws the right-hand sidebar. Press **O** in-game to show or hide it. Grant `nusacore.hud.land` for the sidebar and `nusacore.currency.balance` separately for the **Scrip** row under **Profil**. Neither grants management actions. See the [optional LuckPerms grants](docs/luckperms-setup.md#5-copy-paste-setup).

The server reads the player's own committed balance from memory, and sends a new `nusacore:sidebar_v2` snapshot only if the answer changes. A balance of `0` is shown only when the wallet is ready. The Scrip row distinguishes loading from unavailable, and is removed after the balance permission is revoked. Revoking `nusacore.hud.land` clears the entire sidebar. Land details wait for a snapshot of the current chunk; the player's own balance is not tied to their position. Use the same NusaCore build on both client and server; a build that doesn't support this sidebar channel will not receive it.

The Vanilla+ design uses the game's pixel font and an opaque stone panel so text stays readable over the world. Moss highlights the header; subdued section strips group **Profil** and **Tanah** separately. Keeping Scrip in **Profil** avoids a third panel for one value.

The panel is laid out with `owo-ui` and its surfaces are drawn by `HudSurfaces`, not by owo's grey default, so the stone and moss palette is unchanged. `owo-lib` ships **inside** the NusaCore jar, so a player never installs a library to see a sidebar. Two things the hand-rolled renderer could not do cheaply now come for free: item icons drawn from the game's own textures (the emerald beside the balance), and animation through `AnimatableProperty` — the panel slides in once when it first appears, and the balance flashes moss when its value changes. `NusaSidebarRenderer` keeps the connection epoch, snapshot and visibility; `HudPanel` keeps the layout, so a data change never touches layout code and the reverse.

The sidebar can never crash the game: one failure logs a line and turns the panel off for the session, because a missing HUD is a bad afternoon while a crash on the render path is a lost session.

## `/menu` screen

`/menu` opens the mod's front door: one frame with a left rail of four pages (Klaim, Quest, Guild, Profil), a content area, a fixed message strip, and
a footer. Grant `nusacore.menu.open` explicitly, for example `lp group member permission set nusacore.menu.open true`.
Default is denied, including without LuckPerms. This node grants no claim mutation or protection bypass. A command name
owned by another mod is not replaced.

| Page | What it shows | Channel |
|---|---|---|
| **Tanah** | the chunk you stand on: owner, created, expiry, your own access | claim |
| **Akses** | the trusted list of that chunk, paginated | claim |
| **Klaim** | every claim you own, its trusted count, and whether tax suspended it | panel |
| **Guild** | your guild: members, invites, cap; or the directory and a create button | panel |
| **Quest** | your quests with progress bars and what each pays, plus your points | panel |
| **Pajak** | your open invoices, the total owed, the autodebit switch, a pay button | panel |
| **Profil** | your NusaID, guild, balance and claim blocks, and the online players you can pay | panel |

The rail replaced four horizontal tabs because the menu carries seven pages now, and a rail has room for the count beside
each page. The **strip** under the content is where every result and refusal lands, so a message never pushes the page
you are reading out of view. That was the one real defect in the old layout: a result was appended to the content and
the view scrolled to it.

Pages that are not the chunk under you travel on `nusacore:panel_v1` with their own request, action and result
channels; the claim channel `nusacore:claim_menu_v3` is unchanged. Only the section a page names is encoded, so a guild
page never ships quest rows and a tax page never ships a member list. The contract, the bounds and the action gate
matrix are in [`docs/guild-quest-panels.md`](docs/guild-quest-panels.md).

Guild actions are the ones the commands already implement — create, invite, accept, leave, kick, transfer, rename,
describe, disband — and the panel adds no permission node. A paid action shows its price before the click, and when
creation is not configured the create button is absent rather than disabled; a guild priced at zero is still creatable.
Disband and transfer ask once more, and the row says so. Nothing is shown as done until the committed change arrives as
a new snapshot.

Every control registers its rectangle and its action as it is drawn, so a click can only land on something visible.
That rule replaced a first draft in which the invite-accept and kick buttons had hitboxes that did not line up with the
buttons. The client also checks both panel channels before sending: a server running an older NusaCore shows "belum
mendukung halaman ini" instead of receiving a payload it would disconnect over. Closing the screen ends the panel
session, so nothing keeps pushing snapshots after the menu is gone.

The rail does **not** yet show the per-page counts the design called for (members, quests, unpaid invoices). The payload
describes one page at a time, so those numbers are not available before a page is opened; that needs a small summary
block or packet.

Tax paying settles the oldest invoice first and repeats until the arrears are gone or the balance runs out; the
autodebit switch toggles the claim-tax setting the `/tax` command exposes.

Press **K** in-game to open the screen without typing the command. The key is rebindable under Controls → NusaCore, and
it is ignored while any screen is open so it cannot fire from chat. It runs the same `/menu` command rather than a new
packet, so the permission gate, the reopen throttle, and the "client can receive snapshots" check stay in one place
instead of being repeated on a second entry point; a new packet would also need a protocol bump, and a bump disables the
menu for every client that has not updated yet. Pressing it on a server without NusaCore does nothing, because the
client first checks that the server registered the menu channels.

The Tanah page distinguishes unavailable data, wilderness, your claim, another player's claim, and administrator land.
Online owner names come from the server; cached offline names are used when the server has them, with a UUID fallback
rather than a disk or network lookup. Escape closes the screen, or cancels an open form first. Location mismatches
display unavailable data until a matching server snapshot arrives.

The dedicated server reads only committed in-memory claims while the menu is subscribed. It checks permission and
location on ticks, sending snapshots only when state changes, including claim changes while stationary. A panel page
refreshes once a second while it is open. Closing uses a menu id so a delayed close cannot cancel a newer menu.
Disconnect resets client ordering state. Opening is limited to once per ten server ticks per player.

The bounded claim snapshot channel is `nusacore:claim_menu_v3`; the close request remains `nusacore:close_claim_menu_v1`.
Action requests and results use `nusacore:claim_menu_action_v1` and `nusacore:claim_menu_action_result_v1`. Panel pages
use `nusacore:panel_v1`, `nusacore:panel_request_v1`, `nusacore:panel_action_v1` and
`nusacore:panel_action_result_v1`. A client lacking a channel cannot open the page it carries. Existing
dedicated-server entrypoints are unchanged: singleplayer/integrated-server support is not added.

Visual direction: user-approved Vanilla+ stone panels, pixel edges and a moss-green primary action. A left rail with the
player card, one row per page, and a moss accent on the selected page. The FigCraft source and implementation rationale
are described in [`docs/menu-redesign.md`](docs/menu-redesign.md). ENERGY 2 / RHYTHM 2 / MOTION 2. The screen shows real
fields only; expiry remains `belum diatur`.

The Tanah and Akses content areas are laid out with `owo-ui`, like the sidebar. The four panel pages are drawn directly
with `GuiGraphics` and hand-rolled hit-testing, because slot grids, bars and pagers are simpler and more faithful that
way; the shop screen made the same choice. The frame — scrim, panel, rail, content, strip, footer — is drawn against
`MenuLayout`, which stays the tested contract for where the parts go. `MenuLayoutTest` walks six viewports and fails if
a region leaves the panel, if a navigation row overlaps another, or if the strip collides with the footer. Headings keep
their 1.5x scale through `ScaledTextComponent`, because owo's label draws only at the font's own size.

Focus deliberately stays with the screen: interactive content is wrapped vanilla widgets, so Tab order, narration, and
username typing keep the behaviour they had before the port. A panel page's text form is a vanilla `EditBox` for the
same reason. owo owns the Tanah and Akses layout only.

Claim, release, trust and untrust call the existing server services and display their equivalent command hints. The
server checks action capabilities, ownership, permission nodes, current chunk, menu id and snapshot revision. Trust
changes identify players by UUID rather than a shortened display label. Release asks for confirmation. Pending actions
do not update the view before the database commit.

The earlier 1.21.11 menu screenshots and client tests are in [`docs/menu-redesign.md`](docs/menu-redesign.md).
Rendering the ported menu and the four new pages in a 1.21.1 multiplayer session is **not yet verified**: the code
compiles, the suite passes, and the dedicated server boots, but only a client can show that the pages look and behave as
designed. That check belongs to the manual list below.

## `/lobby`

`/lobby` teleports the executing player to a safe standing position at the Overworld world spawn, from any dimension.

- Spawn source: the Overworld's vanilla world spawn, read when a `/lobby` countdown starts. `/setlobby` and vanilla `/setworldspawn` both update that same position.
- Destination: the spawn column is scanned from the spawn feet block downwards, nearest column first, inside a bounded area. A position is accepted when the ground is a full cube that is not liquid or a hazard and the two blocks of the player body are free. Hazards include blocks that damage without a collision shape, such as a wither rose, fire, and portals, so a position cannot be picked that would burn or teleport the player. Unloaded chunks are skipped, so the command never forces chunk generation and does no disk or database work.
- Failure: a missing Overworld or no safe position within the search bounds reports a message and leaves the player where they were.
- Respawn: vanilla first join and bed or anchor respawn behavior is untouched. `/lobby` never writes respawn data.
- `/lobby` is registered without arguments. If another mod already registers `/lobby`, NusaCore does not replace it. There is no `/spawn` alias and no `/setspawn` command.

### Set the lobby (admin)

Stand at the intended landing spot in the **Overworld**, face the desired world-spawn direction, and run `/setlobby`. It sets the vanilla world spawn to the block at your feet and confirms its coordinates. New `/lobby` requests use their normal safe-position search around that point. Vanilla also uses the new world spawn for new players and players without a valid personal respawn point. Beds and respawn anchors keep their normal behavior.

The setter requires `nusacore.spawn.setlobby`, separate from the player permission `nusacore.spawn.lobby`. To grant it to one admin, use `lp user <admin> permission set nusacore.spawn.setlobby true` in the server console. Run `/setlobby` itself in-game; it takes no coordinates. An existing command of the same name is left in place.

### Countdown

A request does not teleport immediately. The server starts a 5-second countdown (`Messages.LOBBY_COUNTDOWN_SECONDS`) and moves the player only when it finishes.

- Timing: one step per 20 server ticks on the server tick loop. Nothing sleeps, blocks, starts a thread, or touches disk. The countdown length is a constant; moving it to config is future work.
- Feedback: a start message with the full number, then one message per remaining second (`5, 4, 3, 2, 1`), then the success line. Each step plays the vanilla `ui.button.click` sound, with the pitch rising each second; the successful teleport plays `ui.toast.challenge_complete`. Both sounds are attached to the player's entity on the Players channel and sent only to that player.
- Duplicate requests: one countdown per player. A second `/lobby` while one is pending answers with a message and does not restart, extend, or queue it.
- Cancellation: moving, dying, changing dimension, losing the permission node, disconnecting, or the server stopping ends the countdown with a message instead of a teleport. Looking around is not movement. A cancelled countdown cannot be resumed.
- The server re-checks the player's state and permission during the countdown. A countdown already in progress keeps the safe destination it found at the start; moving world spawn changes the destination for subsequent requests.
- Failure: if the server refuses the move at the last second, the player is told and stays where they were; no completion sound plays.
- Cleanup: countdowns are in memory only. A disconnect or server stop removes the pending entry, so a restarted server never resumes one.

## Claims

A claim is one 16x16 chunk in one dimension. The dimension identifier and the chunk coordinates are stored separately, so the same chunk coordinates in the Overworld and the Nether are two different claims.

### One free chunk per player

**Each player owns at most one claim, across every dimension.** Claiming a chunk while already owning one is refused, even if the second chunk is in another dimension. Unclaiming frees the allowance again, but only after the claim's asset tax arrears are cleared: release is refused while the committed tax view reports a debt, naming the amount and pointing at `/tax`. Creating a claim is free; asset tax starts after the first 30 days, bills Overworld claims by the distance ring, and bills Nether and End claims at the belt floor. A claim whose arrears remain after grace is suspended: protection denies every interaction, and `/claim info` and the stick inspection say so. `expires_at` remains `NULL` and no expiry duration is invented.

Administrator claims are exempt from the player allowance and have no player owner. They are created and removed by an administrator.

### Commands

| Command | What it does | Permission |
|---|---|---|
| `/claim` | Claims the chunk the player stands in, if the player owns no claim yet | `nusacore.claim.create` |
| `/unclaim` | Removes the player's own claim in the current chunk; refused while that claim has unpaid tax arrears | `nusacore.claim.unclaim` |
| `/claim info` | Reports the current chunk's state, whether claims are loaded, and whether the claim is suspended for unpaid tax | `nusacore.claim.create` |
| `/claim border` | Toggles a particle outline around claims within one chunk of you, shown only to you: green is yours or trusted, orange is someone else's, white is administrator land | `nusacore.claim.create` |
| `/trust <player>` | Grants all three access scopes: build, containers, use | `nusacore.claim.trust` |
| `/trust <player> <scope>` | Adds one scope: `build`, `containers`, or `use` | `nusacore.claim.trust` |
| `/untrust <player>` | Removes the player from the trusted list entirely | `nusacore.claim.trust` |
| `/untrust <player> <scope>` | Removes one scope; the last removed scope removes the entry | `nusacore.claim.trust` |
| `/claim admin` | Creates an administrator claim on the current chunk | `nusacore.claim.admin` |
| `/claim admin remove` | Removes any claim on the current chunk | `nusacore.claim.admin` |

- Only the owner manages a player claim. Trusted players receive access, never management: they cannot trust, untrust, or unclaim.
- A bare `/trust` grants access only. There is no management scope to grant, and `/trust <player> manage` is rejected as an unknown scope.
- `/trust` and `/untrust` accept a player name or a UUID. A name is resolved from the online player list or the server's profile cache off the tick thread; an explicit UUID never needs a lookup. A name the server has never seen cannot be resolved without a network lookup, so the command reports that the player was not found rather than blocking the server.
- `/claim`, `/claim info` and `/claim border` require a player. Console and command blocks are refused.
- Every command is registered only if the name is free. If another mod already owns `/claim`, `/unclaim`, `/trust`, or `/untrust`, NusaCore logs it and leaves the existing command alone.

### Inspect a block without a command

Hold a regular stick in your main hand, leave your offhand empty, and sneak-right-click a block. The action bar reports the **clicked block's chunk**: yours, another player's, administrator land, unclaimed, or suspended for unpaid tax. It reports loading or unavailable if the server can't answer. The gesture requires `nusacore.claim.create`, doesn't open or change the block, and doesn't show player identities. It sends at most one reply per player every ten ticks.

### Exact LuckPerms grants

Grant each node to the group or player that should have it. Do not grant `nusacore.claim.*` or `nusacore.*` wildcards: a wildcard would also grant `nusacore.admin.bypass`, which skips all claim protection.

For a full `default`/`member`/`staff`/`moderator`/`admin` hierarchy, first-join behavior, and a separated plan for future nodes, see [`docs/luckperms-setup.md`](docs/luckperms-setup.md). The block below is the short version with one admin group.

```
# Every player who may claim, unclaim, trust, and check a chunk
lp group default permission set nusacore.claim.create true
lp group default permission set nusacore.claim.unclaim true
lp group default permission set nusacore.claim.trust true

# Staff who create and remove administrator claims. This does NOT bypass protection.
lp group admin permission set nusacore.claim.admin true

# Staff who must be able to build inside any claim. This does NOT grant claim management.
lp group admin permission set nusacore.admin.bypass true

# Optional: stop a specific player from claiming without touching anyone else
lp user <name> permission set nusacore.claim.create false
```

`nusacore.admin.bypass` is deliberately separate from `nusacore.claim.admin`. Bypass skips protection checks; it does not let the holder create, remove, or manage a claim. Admin commands check `nusacore.claim.admin`, so bypass alone is refused.

No node is granted implicitly. With no permission provider installed, every check falls back to denied, and operator status does not change that.

### Trust scopes

| Scope | Allows |
|---|---|
| `build` | Breaking and placing blocks, attacking blocks and entities, causing explosions that destroy blocks |
| `containers` | Opening chests, barrels, furnaces, hoppers, shulker boxes, and container minecarts |
| `use` | Using an item on a block: buckets, bonemeal, flint and steel, spawn eggs, and similar |

A scope never implies another. The owner has all three in their own claim.

### Protection

Every check is an in-memory lookup by `(dimension, chunk)`. There is no database access in the check path.

Direct player actions are enforced through Fabric API callbacks:

- block break and block attack (`PlayerBlockBreakEvents`, `AttackBlockCallback`);
- right-clicking blocks with an empty hand or an item (`UseBlockCallback`), and item use in general (`UseItemCallback`);
- container opening and other block interactions (`UseBlockCallback` path, classified by whether the clicked block has a container block entity);
- entity interaction and entity attack (`UseEntityCallback`, `AttackEntityCallback`), including container minecarts;
- damage to living entities (`ServerLivingEntityEvents.ALLOW_DAMAGE`).

Two rules apply to every one of them:

1. **The affected position is checked, not only the clicked one.** Using an item on a block changes the neighbouring block in the clicked face direction: a bucket places its source there, flint and steel lights fire there, bonemeal grows the block above. If that neighbour is in another chunk, it needs its own `use` grant, so standing in unclaimed ground and acting across a border is refused. Placing a block is checked as `build` at the position the block will occupy, whatever chunk the clicked block is in: a claimed wall does not stop you placing into the wilderness beside it, and a wilderness wall does not let you place into a claim. When the placement cannot happen because the destination is occupied, vanilla falls back to the clicked block, so that block's own scope (`use`, `containers`, or `build` for a flower pot or a candle on a cake) applies instead.
2. **A source outside a claim cannot act into it, and a source inside cannot act out of it.** The rule is symmetric for pistons, fluid, dispensers, and droppers: both ends must be unclaimed or in the same claim. Hoppers are deliberately asymmetric: they may not pull from a claim they are not in, but a hopper kept inside a claim may write into a container outside it, because that takes nothing from anyone.

Indirect vectors are covered by narrow mixins, because no callback exposes the affected positions:

| Vector | Rule |
|---|---|
| Explosions (TNT, creeper, bed, respawn anchor, end crystal, fireball) | A block inside a claim is destroyed only when a player is attributable through the vanilla owner chain and has `build`. A creeper, a dispenser, or an unattributed explosion destroys nothing inside a claim. |
| Piston push, pull, and destruction | A moved block's source and landing positions must both be unclaimed or both in the piston's own claim. A piston outside cannot push in; a piston inside cannot push out into the wilderness or into another claim. Blocks a push would destroy follow the same matching-state rule. |
| Fluid flow | Fluid may flow only from unclaimed ground to unclaimed ground or within one claim. Water from an unclaimed neighbour or another claim does not enter, and a claim's own water does not spill out into the wilderness. |
| Fire spread and consumption | Fire does not consume blocks inside a claim. A flame inside a claim spreads to nobody: not deeper into the claim, not into the neighbouring wilderness, and not into the claim next door. A flame a player is behind — placing fire, a burning trail — needs `build` where the block catches fire, so an owner keeps a fireplace, an unlit campfire, and a nether portal. A flame with no player behind it (lightning, lava, mob fire) never enters a claim, and a claimed position never sets an entity alight. |
| Hopper and hopper minecart theft | A hopper outside a claim cannot pull from inside it, including the container above it and item entities in its suction box. A hopper inside may work inside its claim and collect from unclaimed ground. |
| Dispenser and dropper output | Output may not cross a claim border in either direction: the device and its target must be both unclaimed or both in the same claim. A device inside a claim may fire within it. Projectiles it launches are checked again where they land. |
| Projectiles (arrows, tridents, dispensed projectiles) | A projectile owned by a player is judged as that player. One with no player owner cannot interact with or break a claimed block. |
| Entity damage | Damage to a non-player entity inside a claim needs a player attacker with `build`. A named non-player attacker (mob, unattributed explosion) is refused. Damage with no attacker at all (falling, drowning, suffocation) stays vanilla. |
| Falling blocks (sand, gravel, anvil) | A falling entity that would land inside a claim is discarded before its block is written, before block-entity data is loaded, and before its own landing callback runs. The removal of the source block is checked the same way, so a claimed block cannot be turned into a falling entity in the first place. |
| Mob block breaking (enderman, silverfish, wither, dragon, zombie, ravager) | Each goal is checked at the block it would change, never at the mob: enderman pickup and placement, silverfish merging and waking friends, the dragon's wall breaking, and a zombie breaking a door. A mob removal through `Level.destroyBlock` is refused inside a claim. |
| Mob farming and grazing (villager, sheep, rabbit, fox, bee, turtle) | Harvesting, replanting, eating grass, raiding a garden, picking berries, growing a crop with bonemeal, laying eggs, and trampling farmland or turtle eggs are refused inside a claim. |
| Mobs that add blocks (snow golem, wither rose) | A snow golem's trail and the rose a wither leaves behind are refused inside a claim. |
| Player item writes (placement, bed head, bucket, pot, candle on cake) | Every block write made while a player is using an item is attributed to that player and checked as `build` at the position it changes. This is what catches the second half of a bed, a bucket's source or pickup, and any future item that writes more than one block. |

Readiness is separate from wilderness. Before the initial claim load finishes, and whenever storage could not be opened, every protection check **denies**. A cache miss is only treated as unclaimed once the load has succeeded. `/claim info` reports "still loading" or "unavailable" instead of "unclaimed" in those states.

Mixin failures are loud, not silent: `nusacore.mixins.json` sets `required: true` and `defaultRequire: 1`, so a Minecraft update that renames a target stops the server instead of leaving claims unprotected without a warning. The cost is that such an update must be fixed before the server will start.

### Deliberate policy, stated so it is not mistaken for a gap

- **PvP is not restricted.** Damage to players is never blocked by claims. This slice adds no PvP flag; that remains a product decision for a later slice.
- **Mob damage to mobs inside a claim is blocked** unless a player with `build` caused it. This is conservative and prevents an unattributed explosion or a mob from clearing a claim's animals.
- **Environmental damage with no attacker stays vanilla**, including fire damage to a player, because a claim cannot meaningfully own a fall.
- **A claim owner's own fire, hoppers, dispensers, and pistons may act inside their claim**; they are not attributed to a player, so the rule is "inside the same claim only". Fire is the one exception that does name an actor: placing fire and lighting a portal need `build` at the position, and once lit the flame burns down without spreading.

### Known residual vectors in this slice

These are not covered and must be treated as open risks, not as launch-safe behavior:

- **Modded automation** that writes blocks or moves items through its own code paths is not covered. Only vanilla hoppers, hopper minecarts, dispensers, droppers, pistons, fluid, fire, the mob goals listed above, and falling blocks are.
- **Mob goals added by other mods** are not covered. NusaCore hooks specific vanilla goal classes, so a modded mob with its own breaking goal is only protected where its write goes through `Level.setBlock` or `Level.destroyBlock` with a `Mob` actor.
- **No claim map.** `/claim border` shows nearby claim outlines with particles; there is no map overlay.
- **Ownership transfer, sub-claims, and per-claim flags** are not implemented, so `ClaimFlags` stays empty.
- **Entity interactions not going through `UseEntityCallback`** (some modded entities, and lead/name-tag style interactions that vanilla routes differently) are only as protected as the callback coverage above.

### Persistence and threading

- Database: SQLite via `org.xerial:sqlite-jdbc`, behind `core/storage/ClaimRepository`. SQL, JDBC, and the driver stay inside `core/storage/sqlite`.
- File: `<world>/data/nusacore-claims.db`, created with its directory on first start. WAL, `synchronous=FULL`, `foreign_keys=ON`, a 5 s busy timeout, and `IMMEDIATE` write transactions.
- Schema: versioned in `PRAGMA user_version` (currently 1). Migrations are an ordered, grow-only list; each version is applied in one transaction together with its version bump. A database newer than the build is refused at startup.
- Claim identity: `(dimension, chunk_x, chunk_z)` under a unique index. Owner is `player` with a UUID or `admin` with none, enforced by a `CHECK`. Trusted players live in their own table with per-player permission sets and cascade with their claim. Timestamps are fixed-width UTC ISO-8601.
- Ordering: `core/claim/ClaimStore` is the only path from storage to cache. A mutation is committed first; only a successful commit activates the cache and completes the caller's result, on the server thread. A duplicate key, a missing claim, or a failed write leaves the cache exactly as it was.
- Concurrency: every mutation of one claim key runs after the previous mutation of that key, so two `/trust` calls cannot each write a copy that drops the other player. A per-owner reservation is taken before a create and released when its future completes, so two chunks in two dimensions cannot both become one player's free claim. A failed create releases both the reservation and the key gate.
- Threading: all database work runs on one daemon worker named `nusacore-claim-storage`; every repository call returns immediately. Opened on `SERVER_STARTING`, closed on `SERVER_STOPPING`.
- Shutdown: `close()` drains accepted operations. If the worker does not finish within 10 s it is interrupted, queued operations are answered `CLOSED` before they can start, and protection is switched to deny-all before the drain so no check can slip through a torn-down view.
- Messages: every player-facing line comes from `core/message`; command code renders a `ClaimResult` key through `MessageText`.

## Manual release checklist (two players, one server)

Run this on the target server image with two real accounts (A and B) and LuckPerms installed. Nothing below is covered by the automated tests, which cannot create a `ServerPlayer`, a `ServerLevel`, or a live connection.

Setup: grant A and B `nusacore.claim.create`, `nusacore.claim.unclaim`, `nusacore.claim.trust`. Give the admin account `nusacore.claim.admin` and, on a separate account, `nusacore.admin.bypass`.

1. **First claim.** A runs `/claim`. Expect the created message. B runs `/claim` in the same chunk: expect "already claimed". B moves to another chunk and runs `/claim`: expect success.
2. **One free chunk, across dimensions.** A goes to the Nether and runs `/claim`. Expect "already own a claim", not a second claim. A runs `/unclaim` in the Nether: expect "not claimed" (A's claim is in the Overworld). A returns to the Overworld claim and runs `/unclaim`: expect success, then `/claim` in the Nether succeeds.
3. **Ownership.** B stands in A's claim and runs `/unclaim`: expect "only the owner". B runs `/trust B` there: expect "only the owner".
4. **Trust scopes.** A trusts B with `build`. B can break and place; B cannot open A's chest (expect the vanilla refusal, no chat line) and cannot use a bucket on A's blocks. A then trusts `containers`: B can open the chest but still cannot use a bucket. A trusts `use`: B can use a bucket.
5. **Untrust.** A runs `/untrust B containers`: B can no longer open the chest but can still build and use. A runs `/untrust B`: B can do nothing inside the claim.
6. **Direct grief attempts.** As B, without trust: break, place, attack a block, open a chest, use a bucket, bonemeal, flint and steel, place a spawn egg, attack an animal, and open a container minecart inside A's claim. Each must be refused with no chat spam.
7. **Cross-border item use.** B stands in the unclaimed chunk next to A's claim and uses a water bucket, flint and steel, and bonemeal on the border block so the affected neighbour is inside the claim. Each must be refused. B does the same on their own side of the border and it must work.
8. **Explosions.** B primes TNT inside A's claim (if B can place it), and separately lures a creeper in. No claimed block may be destroyed. A primes TNT inside their own claim: blocks may be destroyed. Repeat with a bed and a respawn anchor in the Nether.
9. **Pistons.** Build a piston outside A's claim aimed in, and one inside aimed out, with a block to move. Neither may move a block across the border. A piston wholly inside the claim may move blocks inside it.
10. **Fluid.** Place water just outside A's claim so it would flow in. It must not enter. Place water inside the claim: it must flow inside. Then place water inside the claim against the border: it must not flow out into the unclaimed chunk.
11. **Fire.** Light fire next to a flammable block inside A's claim. The block must not burn away.
12. **Hoppers.** Put a chest with items inside A's claim and a hopper outside pulling from it. Items must not move. Put a hopper minecart under the chest: it must not collect. A hopper inside the claim must still work.
13. **Dispenser and dropper.** Aim one from outside into the claim. It must not fire into it. Aim one inside the claim at a block outside it: it must not fire out either. Aim one inside the claim at a block inside it: it must fire.
14. **Projectiles.** B shoots an arrow at a block inside A's claim: it must not break or interact. A shoots inside their own claim: it works.
15. **Falling blocks.** Drop sand or gravel at a claim border so it would land inside A's claim: it must be discarded, not land. An anvil dropped above the claim must not land. Repeat outside the claim: it lands normally.
16. **Mob breaking.** In a test world, spawn an enderman inside A's claim and give it a block to place: it must not place. Spawn a silverfish in stone inside the claim: it must not turn the stone into infested blocks. Break a door with a zombie inside the claim: the door must survive. Confirm each still works in the wilderness.
17. **Mob farming.** In A's claim, a villager must not harvest or replant crops, sheep must not eat grass, a rabbit must not eat carrots, a fox must not pick berries, a bee must not grow crops, a turtle must not lay eggs, and a mob must not trample farmland or turtle eggs. Confirm each works outside the claim.
18. **Snow and wither.** A snow golem walking inside A's claim must leave no snow. A wither killed inside the claim must leave no wither rose.
19. **Bypass.** The account with only `nusacore.admin.bypass` can break and open inside A's claim, but `/claim admin` and `/claim admin remove` are refused. The account with `nusacore.claim.admin` can create and remove an admin claim and is not exempt from protection.
20. **Admin claims.** Create an admin claim at spawn. A cannot build in it even as a normal player; the bypass account can. Remove it with `/claim admin remove`.
21. **Menu.** `/menu` opens the Vanilla+ stone panel. Verify the player model, horizontal navigation, short entrance, visible keyboard focus, and clickable close control. `Tab`/`Shift+Tab` reach the controls; `Enter`/`Space` activate them. Guild and Quest are marked `soon` and do not open. The content area is owo-laid-out, so this is also the check that the port changed nothing visible: the heading keeps its larger size, the owner and expiry sit side by side, the trust badges keep their inset plates, the thin scrollbar still appears on a long page, and `Page Up`/`Page Down` and the wheel still scroll. Click a username field in the trust form and type: the text must appear, which is the check that wrapped vanilla widgets still receive the keyboard.
22. **Menu states.** Run `/menu` in a chunk you own, in an admin claim, in another player's claim, in the wild, and immediately after login before storage is ready. The heading, the owner row, the trust list, and the hint line must match the status, and the expiry row must read "belum diatur" rather than inventing a date.
23. **Menu actions and movement.** Claim a free chunk, add scoped trust, remove one scope, remove all trust, and cancel then confirm release. Success appears only after the server finishes. Repeat after losing the permission node. Teleport with a form or confirmation open: the old chunk must not be mutated. Check form errors and duplicate-click suppression.
24. **NusaHUD.** On the same client/server build, grant `nusacore.hud.land`. Verify **O** toggles the sidebar and that F1 and open screens hide it. Cross a claim border or change dimensions: no stale land details should be shown. Check scaled GUI sizes, including narrow windows, for clipping.
25. **Restart.** Stop the server cleanly and start it again. Re-run step 3 (ownership and trust intact), step 6 (protection still enforced), and check that A still owns exactly one chunk. Confirm the claim database file exists under the world's `data` directory.
26. **Readiness failure.** Start the server with the claim database directory made unwritable (or the file replaced by a directory). Expect a logged storage failure, `/claim info` and the menu to report unavailable rather than unclaimed, every protection check to deny, and no crash. Restore the directory and restart.
27. **Load window.** With a large claim set, run `/claim info` immediately after start and confirm it reports "still loading" rather than "unclaimed", and that protection denies until the log says the cache is ready.
28. **Command conflicts.** With another mod that also registers `/claim`, confirm NusaCore logs the collision, the other mod's command still works, and NusaCore's other commands still register.
29. **Tick cost.** With a few hundred claims, watch server tick time while a player walks through claimed and unclaimed chunks. Protection uses the in-memory cache. The HUD checks eligible players every ten ticks from the committed claim and wallet caches, with no database I/O; unchanged snapshots should not be resent.
30. **Stick inspection.** With the claim-create node, sneak-right-click across a chunk border with a stick and an empty offhand. Expect the action bar to report the clicked chunk rather than the one you're in. Try a chest: it should stay closed during inspection, including on repeated clicks. Verify the reply rate is limited and no inspection happens without the node, without sneaking, or with an occupied offhand.
31. **Scrip in NusaHUD.** With two accounts that have sidebar access, grant the balance node to one. Verify only that player's own balance appears and matches `/scrip`. Grant Scrip while they stand still: the row should update after the grant commits. Revoke the balance node: only the Scrip row should vanish. Revoke the sidebar node: the entire panel should disappear. In a disposable test world, verify loading/unavailable wallet storage doesn't appear as a zero balance.
32. **Claim outlines.** Toggle `/claim border` on account A and check nearby own, other-player and admin claims. Verify B does not see A's particles. Change dimension and confirm only claims in the new dimension are outlined. Toggle off and allow particles to fade. Enable outlines again, then reconnect: they should be off in the new session.
33. **Set the lobby.** In a test world, grant A `nusacore.spawn.setlobby` and B only `nusacore.spawn.lobby`. A sets the lobby on a clear Overworld platform. B's `/setlobby` must be denied; B's `/lobby` from the Nether must land near A's platform. Restart the test server and repeat B's teleport to check persistence.
34. **Guild settings.** With no `config/nusacore-guild.json`, `/guild create X` must refuse with "not configured" and name `creationPrice`, and the server log must say guild features are disabled. Write the file with `creationPrice` and `memberCap`, restart, and confirm creation works.
35. **Guild creation and price.** Grant A `nusacore.guild.create` and give A exactly the configured price. A runs `/guild create Nusa`: the guild exists, A's `/scrip` balance is 0, and `/guild` shows A as owner. Repeat with a balance below the price: the refusal must name the price and A's balance must not move.
36. **One guild per player.** B runs `/guild create Other`: refused. A runs `/guild create Second`: refused. Confirm only one guild exists in `/guild list`.
37. **Invite, accept, and the cap.** A runs `/guild invite B`; B gets a hint line and `/guild invites` lists Nusa. B runs `/guild accept Nusa` and `/guild` shows B as a member. Set `memberCap` to 2 and restart: a further invite must be refused with the cap in the message.
38. **Roles.** B runs `/guild kick A`: refused as not owner. B runs `/guild rename X` and `/guild disband confirm`: both refused. A runs `/guild kick B`: B is removed and B's `/guild` says no guild.
39. **Owner cannot leave.** A runs `/guild leave`: refused with the transfer-or-disband hint. After `/guild transfer B confirm` by A, B is owner, A is a member, and A can now leave.
40. **Rename and describe.** A runs `/guild rename NusaCore`: charged `renamePrice` and the new name appears in `/guild list`. Repeating the same name must refuse and charge nothing. Same for `/guild describe`.
41. **Disband refund.** Note the guild's recorded purchase price. A runs `/guild disband` (no confirm): a prompt, nothing changes. Then `/guild disband confirm`: the guild is gone and the owner's balance rose by the configured share of the recorded price, not of the current config. Change `creationPrice` and repeat on a fresh guild to confirm the refund still follows what was paid.
42. **Guild persistence.** Restart the server and confirm guild name, description, members, and roles survived, and that the economy database still holds the wallet rows.
43. **Guild atomicity.** Make the guild database unwritable or replace it with a directory, then start the server: guild storage must log unavailable, every `/guild` command must refuse without charging, and the wallet must be unaffected.
44. **Shop keeper.** As staff, `/shop npc spawn` places a villager named `Penjual` that does not move, cannot be hurt, and has no trades. Right-clicking it opens the NusaCore shop; the vanilla trade screen must never appear. `/shop npc remove` removes it. Restart the server: the keeper is still there. **The right click is the only way in**: there is no `/shop sell` and no command that opens the screen; `/shop` only says where the shop is, and with no keeper spawned nobody can sell at all.
45. **Shop prices.** With `config/nusacore-shop.json` present, `/shop prices` lists prices and the log says how many items are priced. Remove the file and restart: the log names `config/nusacore-shop.json`, and `/shop prices` reports not configured.
46. **One sale, and the box is a chest.** A carries 37 wheat, 3 diamonds, and 4 dirt. A right-clicks the keeper: a staging box sits above the bag, nothing scrolls, and no row lists the shop's other prices. Click the wheat stack: it appears in the box with its count and the strip under the box shows what it would pay; that figure must equal what the sale then pays. Shift-click the diamonds: both stage. Click the dirt: it is dimmed, says the keeper does not buy it, and refuses to stage. Hover a bag stack: the tooltip names what one unit pays now. Click a staged slot: the whole type returns to the bag and the total falls back. Then resize the window from wide to small and back: both grids stay whole, the slots shrink rather than a row vanishing, and a result message never pushes the box out of view.
47. **The amount is a choice.** Stage 16 of 37 wheat and press `Jual semua`: exactly what the box showed leaves the bag, `/scrip` rises by the total that was on screen, and the remaining 21 stay. Stage 16 more: the strip names the bulk penalty before the button is pressed, and the sale pays less per unit than the first one. Then note the price, wait an hour of real time without selling, and reopen the shop: it is one point higher. Restart the server during that hour: the price is still derived from the last sale, not reset.
48. **A sale that cannot be saved.** Replace the economy database file with a directory and start the server. Right-clicking the keeper must say the storage is not available, take nothing, and leave the inventory unchanged. Restore the file and confirm a sale works again.
49. **A client without NusaCore.** With a client that has no NusaCore, right-clicking a keeper must say the screen needs the client mod and take nothing — there is no chat fallback, and no sale is possible without `nusacore.shop.sell`.
50. **Suspension is visible and blocks release.** In a disposable test world, claim a chunk and let an asset invoice pass its three-day grace (stop the server, move the system clock forward 34 days, and restart). `/claim info` must add the suspension line after the ownership line, and sneak-right-clicking the claim with a stick must say "suspended", not "yours". Building inside it must be refused for the owner and for a trusted player, while walking through still works. `/unclaim` and the menu's release action must be refused with the amount owed and a pointer to `/tax`; the claim must still be there afterwards. Pay the invoice in full, run `/claim info` again, and confirm the line is gone and building works. Then `/unclaim` succeeds.
51. **Nether and End claims are billed.** In the same test world, claim a chunk in the Nether (and separately the End) and advance a cycle. `/tax list` must show an asset invoice for that claim at `assetTaxBeltPrice`, not zero and not the frontier price. Confirm the same chunk coordinates in the Overworld are a separate invoice, and that an administrator claim never appears in anyone's `/tax list`.
52. **Starter quests.** On a fresh world with the shipped `config/nusacore-quests.json`, the log says `Quest config config/nusacore-quests.json applied 3 of 3 quest(s)` and `/quest list` shows the three starter quests. Stop and restart: the log says `applied 3 of 3` again and `/quest list` still shows three, not six.
53. **Quest feedback.** With `nusacore.quest.list` and `nusacore.quest.info` granted, break stone until the starter block quest finishes. Expect action-bar progress while mining (at most one line every two seconds) and one chat line on completion naming the reward. `/quest` balance and `/quest info` must agree with it.
54. **Quest content is authoritative only over its own entries.** `/quest create personal admin any 1 0 10 0 Handmade`, then restart. The handmade quest must still be there next to the shipped three. Remove one entry from the config file, restart: that quest is still listed, and only `/quest delete` removes it. Add an entry with a missing `title`, restart: the log names that entry, the server starts, and the other quests still load.
55. **The keeper is the only door.** With a keeper placed, `/shop` answers "Selling happens at the shop keeper" and `/shop sell` does not exist. Remove every keeper and restart: nobody can sell, and `/shop prices` still lists prices. `/shop npc spawn` restores it. Two players: the one who right-clicks gets the screen; the other does not.
56. **Pay and the Profil page.** With `nusacore.currency.pay` and `nusacore.profile.view` granted, A runs `/pay B 100`: the prompt shows B's name, NusaID and guild plus a clickable `[Send]`, and no Scrip moves until the click. Click once: both balances move by exactly 100 and each player gets a line. Click the same prompt again: B's balance must not change. Open `/menu` → **Profil**: the card shows A's NusaID, its balance matches `/scrip`, and B is in the online list; press `Bayar`, type a number, press Enter: the same atomic move. Refuse an amount above the balance, paying A, and a target who logs off before the click, each without moving Scrip. Restart the server, then make a panel payment of the same amount to the same player: it must move Scrip, not report success for the previous run's transfer.

## Test build and Gradle build

`.\gradlew.bat build` produces the distributable 1.21.1 artifact at `build/libs/nusacore-0.2.3.jar`, with the sources jar beside it. For a multiplayer check, use that same JAR on the Fabric 1.21.1 client and a separate test server. Both need Fabric API. To enable the commands and sidebar, use a 1.21.1 LuckPerms build on the server and follow the [permission setup](docs/luckperms-setup.md#5-copy-paste-setup). Use a fresh test world, not a production world saved by a newer Minecraft version.

`java` is not on `PATH` and `JAVA_HOME` is not set globally in this environment, so point `JAVA_HOME` at a Java 21 JDK before building. The Gradle-managed JDK works:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.gradle\jdks\jdk-21.0.12.1+1"
.\gradlew.bat build --no-daemon
```

[`gradle.properties`](gradle.properties) lists the 1.21.1 dependency pins. The earlier TinyRemapper workaround at `build/port-verify/nusacore-0.2.0-mc1.21.1-test.jar` is kept only as a historical fallback for the Loom jar-splitting failure that has since stopped reproducing; it is not needed for a normal build. Do not reuse a stale JAR in `build/libs` without checking its `fabric.mod.json` for the Minecraft version. NusaCore does not require Voxy or VoxyServer.

## Compatibility evidence

Main, client and test sources compile against Minecraft and Fabric **1.21.1**, and `.\gradlew.bat build` produces the distributable artifact. The current Gradle run passed **771 tests** across 92 suites with none failed, errored or skipped. The suite includes a check that every one of the **34** targets in `nusacore.mixins.json` and its injected members exists on the real 1.21.1 classes, plus a check that `nusacore.icys.mixins.json` is packaged, targets `icy.betterhorses.net.HorseManagement`, and stays `required: false` (its injected members cannot be checked without that mod on the test classpath), a pipeline test that runs vanilla's own interaction and break code with the production hooks attached, the guild suites that drive real Brigadier commands into a real SQLite database, the claim suites that prove a suspended claim says so and a claim with arrears cannot be released, the tax suites that prove a Nether or End claim is billed at the belt floor, and the shop suites that assert the exact bulk prices of GQ-074, that a retried sale does not pay twice, that the box total equals what the sale pays, that the chest layout fits six viewport sizes without a region leaving the panel, that the /menu rail holds every page row without overlapping or leaving the panel, and that every guild and tax outcome has an Indonesian sentence on the panel. None of it is evidence that each vector has been seen in play; see [`docs/compatibility.md`](docs/compatibility.md) for logs and remaining checks.

## Scope decisions

Key claim/guild/quest decisions are recorded in [`docs/guild-quest-planning.md`](docs/guild-quest-planning.md), with claim behavior and current evidence described here. Claims remain one free-created player claim per player across dimensions; asset tax is collected and bills every dimension, the Overworld by distance and the Nether and End at the belt floor. Ownership transfer, guild/quest pages, and expiry policy are not implemented. Release is refused while a claim has unpaid arrears; reclaim of a chunk that already carries inherited debt is open. No chest-style GUI is planned.

The client has two surfaces: the actionable `/menu` screen and the read-only NusaHUD sidebar. The sidebar omits guild, quest, and rank because those systems are not implemented. The menu adapts to 640x360, 480x270 and 320x240 GUI units, hiding the portrait at narrow widths and keeping controls usable through scrolling or pagination. The FigCraft file supersedes `index-interactive.html` as the approved menu reference. Every menu action remains available by command. AutoModpack is the approved distribution route; its deployment is separate from this UI implementation.

Two-player claim and currency behavior, live LuckPerms grants, packet delivery, HUD rendering and the old furnace/crafting access scenario still require the in-game 1.21.1 check.
