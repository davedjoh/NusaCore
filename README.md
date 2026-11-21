# NusaCore

NusaCore is a client and server Fabric mod for Minecraft 1.21.11. Players install the modpack. The server is authoritative; clients render approved state and send validated requests.

Implemented code: the bootstrap lifecycle, `/lobby`, persistent chunk claims, the Vanilla+ `/menu` screen with land actions, optional land HUD, and the phase-one Scrip wallet/ledger with `/scrip` balance and online-player admin grant. Guild, quest, tax collection, transfer, claim-boundary rendering and expiry policy remain unimplemented or deferred. Code presence is not deployment or dedicated-server acceptance.

## Scrip foundation

The Scrip wallet is an integer `long` per player, backed by the separate world database `data/nusacore-currency.db`. `/scrip` reads the caller's balance; `/scrip grant <player> <amount>` grants a positive amount to an online player. Permission nodes are `nusacore.currency.balance` and `nusacore.currency.admin.grant`; permissions default-deny, including for operators unless the permission provider grants the node. There is no transfer, shop, tax collection, guild, quest, or currency UI in this slice. See [`docs/currency-ledger.md`](docs/currency-ledger.md) for the implementation contract and boundaries; [`docs/tax-invoice.md`](docs/tax-invoice.md) is a draft for a later phase and does not authorize collection.

## `/menu` claim screen

`/menu` opens a screen inside NusaCore, not an always-visible HUD. Grant `nusacore.menu.open` explicitly, for example `lp group member permission set nusacore.menu.open true`. Default is denied, including without LuckPerms. This node grants no claim mutation or protection bypass. A command name owned by another mod is not replaced.

The screen distinguishes unavailable data, wilderness, your claim, another player's claim, and administrator land. Online owner names come from the server; cached offline names are used when the server has them, with a UUID fallback rather than a disk or network lookup. Escape closes the screen. Location mismatches display unavailable data until a matching server snapshot arrives.

The dedicated server reads only committed in-memory claims while the menu is subscribed. It checks permission and location on ticks, sending snapshots only when state changes, including claim changes while stationary. Closing uses a menu id so a delayed close cannot cancel a newer menu. Disconnect resets client ordering state. Opening is limited to once per ten server ticks per player.

The bounded menu snapshot channel is `nusacore:claim_menu_v3`; the close request remains `nusacore:close_claim_menu_v1`. Action requests and results use `nusacore:claim_menu_action_v1` and `nusacore:claim_menu_action_result_v1`. The new snapshot channel separates the incompatible layouts before decoding. A client lacking the channel cannot open this screen. Existing dedicated-server entrypoints are unchanged: singleplayer/integrated-server support is not added.

Visual direction: user-approved Vanilla+ stone panels, pixel edges and a moss-green primary action. Horizontal Tanah/Akses navigation, a player portrait and a short entrance animation use Minecraft's native rendering. The FigCraft source and implementation rationale are described in [`docs/menu-redesign.md`](docs/menu-redesign.md). ENERGY 2 / RHYTHM 2 / MOTION 2. The screen shows real fields only; expiry remains `belum diatur`.

Claim, release, trust and untrust call the existing server services and display their equivalent command hints. The server checks action capabilities, ownership, permission nodes, current chunk, menu id and snapshot revision. Trust changes identify players by UUID rather than a shortened display label. Release asks for confirmation. Pending actions do not update the view before the database commit.

Historical local verification: the menu gametest and its related JUnit report recorded 356 passing tests on 2026-11-06; details and limits are in [`docs/menu-redesign.md`](docs/menu-redesign.md). The latest available on-disk JUnit XML currently records 376 tests, 0 failures, 0 errors, 0 skipped, with suite timestamps 2026-11-10T00:23:22.898Z–00:23:34.878Z. This is evidence from an existing run, not a test run performed while updating this README. Dedicated-server acceptance remains outstanding, including real two-account LuckPerms checks and reproduction of the historical crafting-table/furnace access report; see [`docs/compatibility.md`](docs/compatibility.md) for the bounded smoke-run history and verification limits.

## `/lobby`

`/lobby` teleports the executing player to a safe standing position at the Overworld world spawn, from any dimension.

- Spawn source: the Overworld's own world spawn, read live from level data on every call, so vanilla `/setworldspawn` stays the only way to move it. No coordinates are copied into a config and no database is involved.
- Destination: the spawn column is scanned from the spawn feet block downwards, nearest column first, inside a bounded area. A position is accepted when the ground is a full cube that is not liquid or a hazard and the two blocks of the player body are free. Hazards include blocks that damage without a collision shape, such as a wither rose, fire, and portals, so a position cannot be picked that would burn or teleport the player. Unloaded chunks are skipped, so the command never forces chunk generation and does no disk or database work.
- Failure: a missing Overworld or no safe position within the search bounds reports a message and leaves the player where they were.
- Respawn: vanilla first join and bed or anchor respawn behavior is untouched. `/lobby` never writes respawn data.
- `/lobby` is registered without arguments. If another mod already registers `/lobby`, NusaCore does not replace it. There is no `/spawn` alias and no `/setspawn` command.

### Countdown

A request does not teleport immediately. The server starts a 5-second countdown (`Messages.LOBBY_COUNTDOWN_SECONDS`) and moves the player only when it finishes.

- Timing: one step per 20 server ticks on the server tick loop. Nothing sleeps, blocks, starts a thread, or touches disk. The countdown length is a constant; moving it to config is future work.
- Feedback: a start message with the full number, then one message per remaining second (`5, 4, 3, 2, 1`), then the success line. Each step plays the vanilla `ui.button.click` sound privately to that player on the UI channel, with the pitch rising each second; the successful teleport plays `ui.toast.challenge_complete`. Other players hear nothing.
- Duplicate requests: one countdown per player. A second `/lobby` while one is pending answers with a message and does not restart, extend, or queue it.
- Cancellation: moving, dying, changing dimension, losing the permission node, disconnecting, or the server stopping ends the countdown with a message instead of a teleport. Looking around is not movement. A cancelled countdown cannot be resumed.
- Authority: the permission node, player liveness, dimension, and the destination are re-checked by the server during the countdown. The destination is resolved once when the request starts, and the teleport uses the same level the safe position was read from.
- Failure: if the server refuses the move at the last second, the player is told and stays where they were; no completion sound plays.
- Cleanup: countdowns are in memory only. A disconnect or server stop removes the pending entry, so a restarted server never resumes one.

## Claims

A claim is one 16x16 chunk in one dimension. The dimension identifier and the chunk coordinates are stored separately, so the same chunk coordinates in the Overworld and the Nether are two different claims.

### One free chunk per player

**Each player owns at most one claim, across every dimension.** Claiming a chunk while already owning one is refused, even if the second chunk is in another dimension. Unclaiming frees the allowance again. Claim tax is specified for a later phase but is not collected by current code; `expires_at` remains `NULL` and no expiry duration is invented.

Administrator claims are exempt from the player allowance and have no player owner. They are created and removed by an administrator.

### Commands

| Command | What it does | Permission |
|---|---|---|
| `/claim` | Claims the chunk the player stands in, if the player owns no claim yet | `nusacore.claim.create` |
| `/unclaim` | Removes the player's own claim in the current chunk | `nusacore.claim.unclaim` |
| `/claim info` | Reports the current chunk's state, and whether claims are loaded | `nusacore.claim.create` |
| `/trust <player>` | Grants all three access scopes: build, containers, use | `nusacore.claim.trust` |
| `/trust <player> <scope>` | Adds one scope: `build`, `containers`, or `use` | `nusacore.claim.trust` |
| `/untrust <player>` | Removes the player from the trusted list entirely | `nusacore.claim.trust` |
| `/untrust <player> <scope>` | Removes one scope; the last removed scope removes the entry | `nusacore.claim.trust` |
| `/claim admin` | Creates an administrator claim on the current chunk | `nusacore.claim.admin` |
| `/claim admin remove` | Removes any claim on the current chunk | `nusacore.claim.admin` |

- Only the owner manages a player claim. Trusted players receive access, never management: they cannot trust, untrust, or unclaim.
- A bare `/trust` grants access only. There is no management scope to grant, and `/trust <player> manage` is rejected as an unknown scope.
- `/trust` and `/untrust` accept a player name or a UUID. A name is resolved from the online player list or the server's profile cache off the tick thread; an explicit UUID never needs a lookup. A name the server has never seen cannot be resolved without a network lookup, so the command reports that the player was not found rather than blocking the server.
- `/claim` and `/claim info` require a player. Console and command blocks are refused.
- Every command is registered only if the name is free. If another mod already owns `/claim`, `/unclaim`, `/trust`, or `/untrust`, NusaCore logs it and leaves the existing command alone.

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
- item use on a block, with and without an item (`BlockEvents.USE_ITEM_ON`, `BlockEvents.USE_WITHOUT_ITEM`, plus the legacy `UseBlockCallback` route), and item use in general (`UseItemCallback`);
- container opening and other block interactions (`UseBlockCallback` path, classified by whether the clicked block has a container block entity);
- entity interaction and entity attack (`UseEntityCallback`, `AttackEntityCallback`), including container minecarts;
- damage to living entities (`ServerLivingEntityEvents.ALLOW_DAMAGE`).

Two rules apply to every one of them:

1. **The affected position is checked, not only the clicked one.** Using an item on a block changes the neighbouring block in the clicked face direction: a bucket places its source there, flint and steel lights fire there, bonemeal grows the block above. If that neighbour is in another chunk, it needs its own `use` grant, so standing in unclaimed ground and acting across a border is refused. Placing a block is checked as `build` at the position the block will occupy, whatever chunk the clicked block is in.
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

Readiness is separate from wilderness. Before the initial claim load finishes, and whenever storage could not be opened, every protection check **denies**. A cache miss is only treated as unclaimed once the load has succeeded. `/claim info` reports "still loading" or "unavailable" instead of "unclaimed" in those states.

Mixin failures are loud, not silent: `nusacore.mixins.json` sets `required: true` and `defaultRequire: 1`, so a Minecraft update that renames a target stops the server instead of leaving claims unprotected without a warning. The cost is that such an update must be fixed before the server will start.

### Deliberate policy, stated so it is not mistaken for a gap

- **PvP is not restricted.** Damage to players is never blocked by claims. This slice adds no PvP flag; that remains a product decision for a later slice.
- **Mob damage to mobs inside a claim is blocked** unless a player with `build` caused it. This is conservative and prevents an unattributed explosion or a mob from clearing a claim's animals.
- **Environmental damage with no attacker stays vanilla**, including fire damage to a player, because a claim cannot meaningfully own a fall.
- **A claim owner's own fire, hoppers, dispensers, and pistons may act inside their claim**; they are not attributed to a player, so the rule is "inside the same claim only". Fire is the one exception that does name an actor: placing fire and lighting a portal need `build` at the position, and once lit the flame burns down without spreading.

### Known residual vectors in this slice

These are not covered and must be treated as open risks, not as launch-safe behavior:

- **Falling blocks** (`FallingBlockEntity`, for example sand or gravel placed at a claim border, or an anvil dropped above a claim) can land inside a claim. The landing writes a block through entity movement, not through a player block event, and no check is installed for it.
- **Mob block breaking that bypasses block events** (enderman, wither, ravager, and modded equivalents) is not filtered. Some of these go through `Level.destroyBlock` with no player and no callback this slice hooks.
- **Modded automation** that writes blocks or moves items through its own code paths is not covered. Only vanilla hoppers, hopper minecarts, dispensers, droppers, pistons, fluid, and fire are.
- **Claim boundaries are not rendered.** `/claim info` reports state in chat; there is no particle outline or map overlay.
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
15. **Bypass.** The account with only `nusacore.admin.bypass` can break and open inside A's claim, but `/claim admin` and `/claim admin remove` are refused. The account with `nusacore.claim.admin` can create and remove an admin claim and is not exempt from protection.
16. **Admin claims.** Create an admin claim at spawn. A cannot build in it even as a normal player; the bypass account can. Remove it with `/claim admin remove`.
17. **Menu.** `/menu` opens the Vanilla+ stone panel. Verify the player model, horizontal navigation, short entrance, visible keyboard focus, and clickable close control. `Tab`/`Shift+Tab` reach the controls; `Enter`/`Space` activate them. Guild and Quest are marked `soon` and do not open.
18. **Menu states.** Run `/menu` in a chunk you own, in an admin claim, in another player's claim, in the wild, and immediately after login before storage is ready. The heading, the owner row, the trust list, and the hint line must match the status, and the expiry row must read "belum diatur" rather than inventing a date.
19. **Menu actions and movement.** Claim a free chunk, add scoped trust, remove one scope, remove all trust, and cancel then confirm release. Success appears only after the server finishes. Repeat after losing the permission node. Teleport with a form or confirmation open: the old chunk must not be mutated. Check form errors and duplicate-click suppression.
20. **Land chip.** The `O` key toggles a two-line chip in the top-left. It shows the status and one detail line (trusted count, or your own scopes in someone else's claim). It does not appear without `nusacore.hud.land`, and it follows you into a new chunk within about half a second.
21. **Restart.** Stop the server cleanly and start it again. Re-run step 3 (ownership and trust intact), step 6 (protection still enforced), and check that A still owns exactly one chunk. Confirm the claim database file exists under the world's `data` directory.
22. **Readiness failure.** Start the server with the claim database directory made unwritable (or the file replaced by a directory). Expect a logged storage failure, `/claim info` and the menu to report unavailable rather than unclaimed, every protection check to deny, and no crash. Restore the directory and restart.
23. **Load window.** With a large claim set, run `/claim info` immediately after start and confirm it reports "still loading" rather than "unclaimed", and that protection denies until the log says the cache is ready.
24. **Command conflicts.** With another mod that also registers `/claim`, confirm NusaCore logs the collision, the other mod's command still works, and NusaCore's other commands still register.
25. **Tick cost.** With a few hundred claims, watch server tick time while a player walks through claimed and unclaimed chunks. The check is an in-memory map lookup; there must be no database or disk activity per interaction. With the land chip enabled, the only added cost is one cache lookup and one comparison every ten ticks per player.

## Build

Windows PowerShell:

Install a Java 25 JDK and set `JAVA_HOME` to its installation directory (the directory containing `bin/java.exe`). Java is not installed system-wide by this project. Then run from `D:\\mods\\NusaCore`:

```powershell
.\gradlew.bat clean build --no-daemon
```

Pinned build inputs are Minecraft 1.21.11, Fabric Loader 0.20.1, Fabric API 0.141.6+1.21.11, SQLite JDBC 3.53.4.0, and Java 21 (`--release 21`; see `docs/compatibility.md`). `gradle.properties` sets `loom_version=1.19-SNAPSHOT`; `build.gradle` applies `net.fabricmc:fabric-loom-remap` using that property, so Loom is not pinned to the README's formerly stated 1.19.3. Gradle wrapper version is 9.8.2. The artifact version is configured in `gradle.properties` (currently 0.2.0). Fabric Permissions API 0.6.1 and SQLite JDBC 3.53.4.0 are bundled as nested jars. LuckPerms is an optional server runtime provider. NusaCore does not require Voxy or VoxyServer and does not link their classes.

## Compatibility evidence

See [`docs/compatibility.md`](docs/compatibility.md) for pinned coordinates, official source URLs, published metadata, the existing-claim-mod survey and license constraints, the published-versus-runtime-tested distinction, jar and mixin inspection, the historical bounded server smoke result, and which claim behavior is tested versus not verified. The smoke result is historical; it does not verify the current currency code or constitute live dedicated-server acceptance.

## Scope decisions

Key claim/guild/quest decisions are recorded in [`docs/guild-quest-planning.md`](docs/guild-quest-planning.md), with claim behavior and current evidence described here. Claims remain one free-created player claim per player across dimensions; GQ-044 specifies recurring tax in a future phase. Ownership transfer, boundary rendering, tax collection, guild/quest pages, and expiry policy are not implemented. No chest-style GUI is planned.

The client has two surfaces: the actionable `/menu` screen and the read-only land chip (`O`, node `nusacore.hud.land`). Both use committed server data. The menu adapts to 640x360, 480x270 and 320x240 GUI units, hiding the portrait at narrow widths and keeping controls usable through scrolling or pagination. The FigCraft file supersedes `index-interactive.html` as the approved visual reference. Every menu action remains available by command. AutoModpack is the approved distribution route; its deployment is separate from this UI implementation.

Historical runtime evidence and its limitations are recorded in [`docs/compatibility.md`](docs/compatibility.md); that report documents a later bounded server boot that reached `Done` and loaded claims, while it still does not establish live two-player or currency acceptance. The historical 356-test menu/client run is described in [`docs/menu-redesign.md`](docs/menu-redesign.md). The latest on-disk JUnit count is stated above with its XML timestamps and is not a fresh verification claim. Real LuckPerms grants, two-player claim/currency behavior, current mixin application coverage, client network delivery, and the old furnace/crafting access scenario still require dedicated runtime verification.
