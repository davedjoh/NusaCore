# Compatibility evidence

## 0.4.3-dev: contracts, chat quote/undo, and playtime

This is the first build after the deployed 0.4.2 jar. The work below landed on 9–10 December while the version
string still read `0.4.2-dev`, so the number is bumped here to keep the next jar distinguishable from the one
already running on PROD.

- The quest engine counts seven activities instead of two: block break, block place, entity kill, breeding, item craft, item pickup, and item consume, plus the administrator grant. Craft and pickup count the stack size, and breeding is attributed to the player who fed the animals.
- `/quest edit "<title>" <title|target|points|scrip|min|daily|active> <value>` changes a quest in place; the id and progress survive, and `active off` stops it counting without deleting it.
- `/quest help` lists clickable command templates filtered by permission. The sidebar tracks up to three quests with progress bars in a **Quest** section.
- Player contracts exist: `/quest publish`, `board`, `take`, `release`, `cancel`. The escrow is charged in the same transaction that writes the row, progress counts only for the taker, and the payout is the publisher's own money. Quest schema version 3 adds `publisher_id`, `escrow_scrip` and `taken_by`.
- `/menu` gained a fourth bookmark, **Kontrak**, with **Papan**, **Kontrakku** and **Pasang** tabs. The client sends `kind|target|escrow|subject|title` and never decides whether a move is allowed.
- Guild invite and trust forms offer **Pilih pemain**, fed by the online players plus the 24 identities seen most recently. The payload carries the list, so an old client is refused (`PROTOCOL_VERSION` 4).
- `/shop admin`'s **Tambah item** popup gained **Item di tangan**: the server reads the admin's main hand, any registered item, and goes straight to the price ticket. The wire format is unchanged.
- `/shop quote <item> <jumlah>` estimates one sale in chat with the seller's own bulk penalty. It is read-only: no items leave the inventory, no wallet or ledger row is written, and the penalty does not move.
- `/shop admin undo` previews the newest committed catalog change of the current run and `undo confirm` saves its inverse. The confirmation is bound to the admin and the catalog revision, is refused once any newer edit lands, and is persisted through the same atomic config write. One slot, no history and no redo; an unapproved legacy item is not priced again.
- `/playtime` reads the vanilla `play_time` statistic: own hours with `nusacore.playtime.view`, another online player with `nusacore.playtime.others`. NusaCore stores no playtime of its own, and an offline name is refused.
- `/economy stats [days]` prints a staff-only report: how many wallets hold Scrip, the total supply, the mean and nearest-rank median/p25/p90, the richest tenth's share, and the window's faucet, sink and net. Transfers are excluded from faucet and sink because they create and destroy nothing. The report reads the wallet cache and one aggregate ledger query; it never writes.
- Daily snapshots are written when a player leaves and when the server stops: one row per player per WITA (UTC+8) day, holding their balance and lifetime vanilla play ticks. Reconnecting the same day replaces that row. `/economy progress [days]` compares the first and last snapshot per player and reports Scrip per played hour, counting only players with at least an hour between the snapshots. No scheduler runs and no ledger row is written by a snapshot.
- The decision log records GQ-085: a future shop buy side uses finite stock resold from what players sold, deferred until players accumulate Scrip.

- `gradlew.bat build --offline` on Java 21 passed 896 tests in 110 suites with no failures. Jar `nusacore-0.4.3-dev.jar`, SHA256 `557FBA48BCF4465060913126BD4799EE9405FAF276F3635E2F420A84CBA2D905`.
- A local Fabric 1.21.1 client and dedicated server with LuckPerms read `/shop quote minecraft:diamond 20` as 495 at a base price of 25, saw the editor move the price to 30 and the quote rise to 594, then `/shop admin undo` previewed and restored 25 so the quote read 495 again. The config ended at 25, the wallet stayed at 500, and no `SHOP_SALE` row was written.
- A second local run joined a fresh world and `/playtime` answered `You have played under a minute.` from the vanilla counter.
- A third local run joined a fresh world, played 160 ticks and quit; on the next start the economy database had schema version 2 and exactly one `currency_player_days` row for that player: WITA day `2026-12-10`, balance 0, play ticks 164. The row came from the disconnect hook, not from a manual command.

## 0.4.2-dev: Penjual catalog editor

- Quests now count seven activities instead of two: block break, block place, entity kill, breeding, item craft, item pickup, and item consume, plus the administrator grant. Each new kind has one observer; craft and pickup count the stack size, and breeding is attributed to the player who fed the animals. `QuestObjectiveKind` grew the matching values, the command suggests the right registry for each kind, and quest rows in `/menu` now show what the objective asks (for example "Hancurkan batu"). 852 tests in 104 suites.
- `/quest edit "<title>" <title|target|points|scrip|min|daily|active> <value>` changes a quest in place; the id and progress survive, and `active off` stops it counting without deleting it. Titles are quoted because they contain spaces; suggestions are quoted to match. A config-file quest is still rewritten by its file on the next restart.
- The sidebar shows up to three tracked quests with progress bars under a new **Quest** section, and now uses the same leather-and-parchment palette as the `/menu` book. Ordering is daily, then a taken contract, then the nearest ordinary quest; a completed quest leaves the tracker. The snapshot channel moved to `nusacore:sidebar_v3` and the quest section follows `nusacore.quest.list`. The tracked row is only sent when the committed quest state changes.
- `/quest help` lists clickable command templates, filtered by permission, so a player can fill in a create, edit, publish, or move command without remembering its argument order. Tab completion still covers the fixed values; there is no typo autocorrection.
- Tests cover the tracker ordering and cap (`QuestTrackerTest`), the sidebar quest payload (`ClaimHudPayloadTest`), an edit keeping progress while an inactive quest stops counting (`SqliteQuestRepositoryTest`), and the quoted edit command end to end (`QuestCommandsTest`).
- A dedicated 1.21.1 server booted the development jar to `Done` with all seven observed quest kinds wired and no injection errors; the command tree serialized. A real Fabric client then joined it, saw `Stone breaker` at 0/6, broke three stone in survival to read 3/6, broke the rest, saw the completion line in chat, and watched the quest leave the tracker; `/quest help` arrived with clickable command lines. The first snapshot can be sent before the world finishes loading, so the client now resets the sidebar on disconnect only; resetting on join used to drop that answer, and the server does not resend an unchanged snapshot.
- `/menu` gained a fourth bookmark, **Kontrak**, with **Papan**, **Kontrakku** and **Pasang** tabs. Papan takes an open contract, Kontrakku releases a held one or cancels a published one after a second press, and Pasang is a five-field draft (title, kind, subject, target, escrow) whose button is disabled until the wallet and the fields are ready. The client sends `kind|target|escrow|subject|title` and never decides whether a move is allowed; the server re-checks the node, ownership, balance and title ambiguity inside the quest repository. `PanelActionRequest.MAX_TARGET` grew to 192 for that composite. 857 tests in 105 suites; `PanelContractsTest` drives publish, take, release and cancel against the real SQLite repository.
- A dedicated 1.21.1 server and a real Fabric client then drove the page: `/menu` → Kontrak → Pasang, typed the title, published "Escort the cart" for a 100 Scrip escrow, saw it in Kontrakku as `menunggu pengambil`, cancelled it on the second press, and read `Kontrak Escort the cart dibatalkan. 100 Scrip kembali ke saldo.` The economy database ended with the wallet back at 500, one `-100 QUEST_ESCROW` and one `+100 QUEST_ESCROW_REFUND` row, and no contract row left behind. The smoke ran on the rebuilt jar (SHA256 `4E1C22A3097089C7DF36824D7B867E548CD9F11EB8EAA9D7D37FB6EA2E9575C2`); the four screenshots are in the local smoke lab, not the repository.

- `gradlew.bat build --offline` on Java 21 passed 809 tests in 99 suites. Tests cover denied edits, stale admin revisions, conflicting file changes, the seller's quote when a base price changes, adding an item from the main hand, and refusing a non-roster add for an admin who is not holding it. Both the player-facing selling screen and the book UI are unchanged from 0.4.1.
- `/shop admin` now opens a source popup. `Pilih dari daftar` keeps the approved roster, and `Item di tangan` reads the admin's main hand (any registered item, vanilla or modded) and goes straight to the price ticket with the item icon; a priced held item opens its edit ticket instead. The server verifies the main hand on every add and the client never asserts it. The wire format is unchanged.
- A local Fabric 1.21.1 client and dedicated server with LuckPerms denied `/shop admin` without the catalog node and opened it after the grant. The smoke run exercised search, pagination, keyboard price entry, resize to 320×240 GUI units, adding sponge with cancel and confirmed removal, adding an iron ingot from the hand at 5 Scrip, editing the held diamond, and the empty-hand popup. It also checked that Tab and arrows never focus the dimmed page.
- The same run quoted and paid 15 Scrip for the three held-added iron ingots and 84 Scrip for two diamonds and three raw iron without restarting. After shutdown, the JSON retained only the diamond price change (25 to 30) and the new iron price (5). SQLite held sale rows of 15, 60 and 24 Scrip and a balance of 99. Screenshots `tambah-popup.png`, `tambah-held-harga.png`, `tambah-held-edit.png` and `tambah-popup-ringkas.png` in the smoke run directory show the real UI; an earlier capture was a stale frame, and the compact popup clipped its hint and showed the dimmed catalog around its edges, both fixed before this evidence was taken.
- The development build was not deployed to production. The smoke ran on a 14,166,660-byte jar, SHA256 `F91C34C5EBA17F605F041AB54CDDCE46A944C8CCA7AC36EDB10357A2ABAEBF3E`. The source changed after that run (the claim corner-order fix, the player picker, then player contracts), so a rebuild no longer reproduces those bytes.
- `/menu` now offers **Pilih pemain** in the guild-invite and trust forms. Every panel payload carries the players online plus the 24 identities seen most recently, ordered by `PlayerDirectory`; the client filters that list by typing and fills the name field, and the existing action still sends it. The picker sends nothing on its own. The list rides on the payload, so an old client is refused rather than shown half a page (`PROTOCOL_VERSION` 4). 835 tests in 102 suites.
- Player contracts exist: `/quest publish`, `board`, `take`, `release`, `cancel`. The escrow is charged in the same transaction that writes the row, progress counts only for the taker, and the payout is the publisher's own money, so a contract cannot create Scrip. Quest schema version 3 adds `publisher_id`, `escrow_scrip` and `taken_by`. Nine repository tests cover the escrow charge, the single taker, a refused publish beyond the wallet, release, cancel with refund, a finished contract being uncancellable, and the publisher's own work not counting. 844 tests in 102 suites.

## 0.4.1: restore the book and fix claim release

- `gradlew.bat build` on Java 21 passed 787 tests in 94 suites, including a click regression that used to collapse the claim instead of arming release. The 0.4.1 jar contains the same four book textures as the deployed 0.3.6 jar.
- A local Fabric 1.21.1 client joined a dedicated test server running the packaged 0.4.1 jar and LuckPerms. It opened and reopened the book, switched to Quest and Guild, and typed into the claim access form. At 320×240 GUI units, the first release click left both test claims intact. Confirming removed only the selected rectangle; the client displayed `Klaim dilepas.` and reopening SQLite after shutdown showed only the other claim.
- A second local run exercised the Penjual counter: refused bread, quote-gated sale, keyboard staging, resize to 320×240, close and reopen. The server quoted and paid 591 Scrip for 20 diamonds and 12 raw iron; SQLite ended with a 1,071 wallet and exactly two `SHOP_SALE` rows.
- The book and panel now share the server-issued menu ID. Their page request uses `nusacore:panel_request_v2`, so update both the client and server.
- On 2026-12-03 PROD-telcraft was stopped, backed up to `.nusacore-rollbacks/20261203-035011-0.4.0-to-0.4.1.tDBEKN` (0.4.0 jar plus claims and currency DBs), and started on 0.4.1 (`sha256 920056170abd8947b9053c0b2264900d88034157cefcc8f05400fee0ac7b2239`). The startup log shows `nusacore 0.4.1` and `Done (13.236s)`; AutoModpack's projection serves `mods/nusacore-0.4.1.jar` (sha1 `4de4e702a365352c45d91a6ccd5caf728119c21d`). Two-account production acceptance and the hour-long bulk-recovery check remain manual.

## Minecraft 1.21.1 port status

`main` targets **Minecraft 1.21.1**, using Java 21, official Mojang mappings, Fabric Loader `0.20.1`, Fabric API `0.116.18+1.21.1`, Permissions API `0.3.1` and SQLite JDBC `3.53.4.0`. The Gradle pins are Loom `1.17.21` and Gradle `9.8.2`; see [`gradle.properties`](../gradle.properties). The earlier 26.2 and 1.21.11 work is preserved on branch `port-1.21.11-wip` and is not a build target. [`LuckPerms 5.4.140`](https://modrinth.com/plugin/luckperms/version/v5.4.140-fabric) lists Fabric 1.21.1 support and is the optional permission provider for the test setup; live grants were not part of the smoke check.

The port uses 1.21.1's [HUD render callback](https://github.com/FabricMC/fabric-api/blob/1.21.1/fabric-rendering-v1/src/client/java/net/fabricmc/fabric/api/client/rendering/v1/HudRenderCallback.java), key bindings and menu input, split client/server entrypoints, resource locations, the profile cache, and the vanilla spawn and particle APIs. Claim and wallet schemas are unchanged. The protection mixins remain required, with `defaultRequire: 1`; explosion filtering runs during 1.21.1 block finalization and fire contact still does vanilla damage. The server checks permissions and owns all claims and Scrip changes.

| Local verification | Result |
|---|---|
| Loom `.\gradlew.bat build` with a Java 21 JDK | `BUILD SUCCESSFUL`; 473 tests across 54 suites, 0 failed, 0 errored, 0 skipped. Artifacts: `build/libs/nusacore-0.2.0.jar` and `nusacore-0.2.0-sources.jar`. |
| Java 21 compile against the actual 1.21.1 Minecraft and Fabric artifacts | Main, client and test sources passed independently. |
| Mixin target resolution | `MixinTargetTest` resolves all 32 configured mixins against the real 1.21.1 classes and asserts every injected method, redirect, wrap-operation and shadow exists. `MixinMetadataTest` asserts the config and the packaged classes are the same set and that each mixin names exactly one Minecraft target. |
| Vanilla pipeline | `VanillaAccessPipelineTest` runs the real `ServerPlayerGameMode.useItemOn`, `BlockItem.place` and `destroyBlock` with the production hooks substituted at Fabric's call sites. |
| JUnit Platform (earlier isolated run) | 396 passed; 0 failed, errored or skipped. XML: `build/port-verify/junit-1.21.1/TEST-junit-jupiter.xml`. |
| Fabric Loader in an isolated directory | Loaded the intermediary-mapped test JAR, ran the NusaCore dedicated-server entrypoint and checked all ten transformed mixin targets of that earlier slice. Log: `build/port-verify/fabric-transform-1.21.1.log`. |

The earlier Loom blocker is resolved: the run that failed before compilation with `ReadOnlyFileSystemException` while splitting the Minecraft jars (`build/downgrade-split.log`) does not reproduce, and `remapJar` now produces the distributable 1.21.1 artifact. `build/libs/nusacore-0.2.0.jar` contains the client classes (`NusaSidebarRenderer`, `ClaimMenuScreen`) and the nested SQLite JDBC jar, so the separate TinyRemapper test JAR `build/port-verify/nusacore-0.2.0-mc1.21.1-test.jar` is no longer the only usable build. Do not reuse the older `build/libs` jar from before this run; it was built for 1.21.11 and does not contain NusaHUD.

Gradle needs an explicit Java 21 `JAVA_HOME` in this environment; the Gradle-managed JDK under `~/.gradle/jdks` works. `java` is not on `PATH` and `JAVA_HOME` is not set globally.

Follow the [two-player checklist](../README.md#manual-release-checklist-two-players-one-server) before deployment. The in-game HUD/menu, LuckPerms grants and claim behavior on a running server are not established by compilation or mixin application. The results for 1.21.11 and 26.2 below are historical.

## Anti-grief slice: mob and indirect block mutation

The slice closes the two vectors the earlier build documented as residual â€” falling blocks landing inside a claim, and mob block breaking that bypasses block events â€” and attributes every block write made during a player's item use to that player, which catches the second half of a bed, a bucket's pickup and placement, and any future item that writes more than one block.

35 mixins are configured in [`nusacore.mixins.json`](../src/main/resources/nusacore.mixins.json); the optional `HorseManagementMixin` in `nusacore.icys.mixins.json` and `FishingRealConvertMixin` in `nusacore.fishing.mixins.json` add one each when their mod is installed.

The 1.21.1 API forced these changes from the 1.21.11 original, each found by a compile or by `javap` on the real classes rather than assumed:

| Area | 1.21.11 | 1.21.1 |
|---|---|---|
| `ItemStack.use` | `Item.use` returns `InteractionResult` | `Item.use` returns `InteractionResultHolder<ItemStack>`, so the wrap-operation returns a holder |
| `BucketItem.emptyContents` | injects at the `environmentAttributes()` call | that call does not exist; the guard injects at `HEAD` and returns `false` |
| `BucketPickup.pickupBlock` | takes a `LivingEntity` | takes a `Player` |
| `EnderDragon.checkWalls` | `checkWalls(ServerLevel, AABB)` calling `ServerLevel.removeBlock` | `checkWalls(AABB)` calling `Level.removeBlock` |
| `Silverfish$SilverfishWakeUpFriendsGoal.tick` | one `Level.setBlock` | a `Level.destroyBlock(BlockPos, boolean, Entity)` and a `Level.setBlock`, so both are guarded |
| `Bee$BeeGrowCropGoal.tick` | redirects `setBlockAndUpdate` | also redirects `BonemealableBlock.performBonemeal`, which is the call that actually grows the crop |
| Inner goal classes | `animal.fox.Fox$â€¦`, `animal.rabbit.â€¦`, `animal.turtle.â€¦`, `animal.bee.â€¦`, `animal.golem.SnowGolem`, `npc.villager.Villager` | flat `animal.Fox$â€¦`, `animal.Rabbit$â€¦`, `animal.Turtle$â€¦`, `animal.Bee$â€¦`, `animal.SnowGolem`, `npc.Villager` |
| Resource key | `ResourceKey.identifier()` | `ResourceKey.location()` |
| Advancement package | `net.minecraft.advancements.criterion` | `net.minecraft.advancements.critereon` |

Three test-harness gaps were found and fixed rather than worked around:

- The ASM reader in `MixinMetadataTest` and `MixinTargetTest` only understood `@Mixin(targets = "â€¦")` as a single string, so every `@Mixin(targets = {â€¦})` mixin looked like it targeted nothing. It now reads the array form too.
- The container check recognises a block that opens a menu through `MenuProvider`, plus the ender chest, which carries no container block entity at all.
- The pipeline test's `ServerPlayer` stub had to answer `serverLevel()`, and a container test had to put its block into the fake world before the guard could read it.

The protection-hook decision also changed shape while porting, because the old one was wrong in two ways the pipeline test exposed:

- **Placing a block no longer consults the support's scope.** A claimed wall used to block placing into the wilderness beside it. Placement is `build` at the destination; when the destination is occupied, vanilla falls back to the clicked block and that block's own scope (`use`, `containers`, or `build` for a flower pot and a candle on a cake) applies instead.
- **A missing protection instance inside a callback is now deny.** The callbacks are installed only by the server entrypoint, so `null` there means the server is running without a claim view. The old code answered allow.

What this does **not** establish: that each goal runs its guarded call in a live game. The tests execute the hook bodies and the vanilla interaction pipeline, not a running server's transformed tick methods. The manual checklist's mob items still need a live world.

A dedicated `runServer` boot on 1.21.1 reached `Done (4.924s)!`, opened the claim database, loaded the cache, and logged `Mixing â€¦ from nusacore.mixins.json into â€¦` for **29 of the 32** mixins. The three that do not appear are `PistonStructureResolverMixin`, `ServerExplosionMixin` and `HarvestFarmlandMixin`: their target classes are not loaded during a startup that no player joins and no villager exists in. That is the same limitation the earlier slice recorded for the first two. Log: `build/port-verify/runserver-mobs.log` and `run/logs/debug.log`.

## Fishing Real and Stardew Fishing: which mod decides the catch

Fishing Real and Stardew Fishing both hook `FishingHook.retrieve`, and Fishing Real's hook runs first. It converts the rolled loot into a live entity a few instructions after `LootTable.getRandomItems`; Stardew Fishing intercepts the same method later to open its minigame. Left alone, the fish is already swimming when the bar appears, so the minigame decides nothing and winning or losing produces the same fish.

`FishingHookRetrieveMixin` (strict config, `require = 0`) marks the stretch of `retrieve` in which the loot is rolled. `FishingRealConvertMixin` (optional config) asks `core/compat/FishingRealCompat` whether to return `null` from `FishingReal.convertItemStack` for a stack in `stardew_fishing:starts_minigame` while that stretch is open. Returning `null` is Fishing Real's own "nothing to convert" answer, so the fish stays in the loot list Stardew Fishing reads, and the conversion Stardew Fishing performs itself after a won minigame runs outside the stretch and still produces a real entity.

The stretch is a time window because a Mixin injection cannot wrap a method in `try/finally`; a window that is never closed expires after two seconds instead of disabling the patch for the rest of the run. Two consequences are worth recording:

- Only items in `stardew_fishing:starts_minigame` are deferred. A fish from a mod with no Fishing Real mapping still comes out as an item, and a treasure-chest roll still comes out as items, exactly as before.
- A player who runs `/stardew_fishing toggle_minigame` receives fish as items, because the deferred reward never reaches a minigame. No player on the server is in that state; re-enabling the minigame restores the entity.

What this does **not** establish: that the ordering is right in a live game. `FishingRealCompatTest` covers the window state machine, and `MixinTargetTest` proves `retrieve` exists on 1.21.1, but the two-mod interaction needs a client that plays the minigame.

## Guild core slice

`/guild` implements the settled guild decisions and nothing beyond them. The rules are pure functions
(`core/guild/GuildRules`) over an immutable committed state (`GuildState`), and the SQLite repository runs that same
decision inside its write transaction, so "owner only", "one guild per player", "not full", and "can afford it" are
true at the moment of the write rather than when a command was parsed.

What is settled and implemented: one guild per player (GQ-018), Owner and Member only (GQ-019), owner-only kick,
rename, description, transfer and disband (GQ-012, GQ-021), an explicit confirmed ownership transfer (GQ-022), a
member leaving while the owner cannot (GQ-023), one server-wide member cap (GQ-024), one global creation price paid
from the founder's own wallet and recorded on the guild (GQ-017, GQ-025), and a disband refund below that recorded
price (GQ-014).

What is open and therefore absent: referral rewards and qualification (needs guild-quest contribution, GQ-020), the
officer role, the guild tree, GP, quests, guild tax, and a guild treasury.

The economy numbers have no default, because the decision log leaves them open and says an open parameter must not be
filled in silently. `config/nusacore-guild.json` supplies them; a missing or out-of-range value disables the command
that needs it and names the setting. `GuildConfig` is a record of `Optional` values for that reason, and a test asserts
that an empty document is unconfigured rather than zero.

Atomicity is the reason guilds live in the economy database rather than a new file: GQ-026 requires a purchase to be
atomic and auditable, so the debit, its ledger row, the guild row, and the owner row commit in one transaction. Two
files would need a compensating refund for every failure between them. The guild schema records its own version in
`nusacore_schema` because `PRAGMA user_version` already belongs to the wallet.

Three behaviours worth knowing, each covered by a test:

- A replayed operation id is refused as `ALREADY_APPLIED` before the rules run, so a retried command cannot charge
  twice.
- The refund follows the price recorded on the guild, not the configured price of the day, so a later configuration
  change cannot inflate a refund.
- A member row for a player in two guilds is impossible even if a future code path forgets the rule: a unique index on
  `guild_members.player_uuid` is the last word, and a test inserts one directly to prove it.

What this does not establish: that `/guild` behaves correctly on a live server with LuckPerms and real accounts. The
tests drive the real dispatcher, permission gate, service, and SQLite file, but no client connected.

Two dedicated-server boots on 1.21.1 were used to check the wiring rather than the rules. With
`run/config/nusacore-guild.json` present, the server logged `Guild storage loaded 0 guild(s)` and reached
`Done (4.924s)!` with no guild warning. With the file removed, it logged
`Guild features are disabled: config/nusacore-guild.json does not exist` and still reached `Done (5.335s)!`, which is
the intended behaviour: a missing setting disables guild commands instead of stopping the server or inventing numbers.
The same boot created `guilds`, `guild_members`, `guild_invites`, and `nusacore_schema` in the existing economy
database, with `nusacore_schema` at `guild v1` and the wallet's `PRAGMA user_version` still at 1.

A third boot loaded a guild that had been inserted straight into the database, and logged
`Guild storage loaded 1 guild(s)` before reaching `Done (4.813s)!`. That is evidence the load path reads real rows, not
just the empty case. Logs: `build/port-verify/runserver-guild.log`, `runserver-guild-unconfigured.log`, and
`runserver-guild-seeded.log`.

## Historical port to Minecraft 1.21.11

The target was moved down from 26.2 to 1.21.11. Build inputs now: Minecraft `1.21.11`, Fabric Loader `0.20.1`, Fabric Loom `1.19.3` (Gradle 9.8.2, plugin id `net.fabricmc.fabric-loom-remap`), Fabric API `0.141.6+1.21.11`, Java 21 (`--release 21`), Mixin `JAVA_21`, Fabric Permissions API `0.6.1` (0.7.0 is a Java 25 class file and cannot be read by a Java 21 compiler), SQLite JDBC `3.53.4.0`. 1.21.11 is obfuscated, so the build applies `loom.officialMojangMappings()`; the sources still use native Mojang names.

Compile-level changes the port forced, each confirmed by a compiler error rather than assumed:

| Area | 26.2 | 1.21.11 |
|---|---|---|
| Networking registry | `PayloadTypeRegistry.clientboundPlay()/serverboundPlay()` | `playS2C()/playC2S()` (Fabric API networking 5.1.6) |
| World data path | `LevelResource.DATA` | not present; `LevelResource.ROOT.resolve("data")` |
| Chunk coordinates | `ChunkPos.x()/z()` | public fields `x`/`z` |
| Screen render | `extractRenderState(GuiGraphicsExtractor, â€¦)`, `gui.screen()`, `gui.setScreen` | `render(GuiGraphics, â€¦)`, `client.screen`, `client.setScreen` |
| Screen text | `graphics.text` / `textWithWordWrap` | `drawString` / `drawWordWrap` |
| Candle blocks in the hazard test | `Blocks.DYED_CANDLE.red()` | `Blocks.RED_CANDLE` |

`ResourceKey.identifier()` and `Level.dimension()` kept their 26.2 shape in 1.21.11, so no change was needed there.

Test wiring changed for remapping: `jar` is now the unremapped dev jar and `remapJar` the distributable. `BootstrapMetadataTest` reads `remapJar` (Loom injects the nested-jar list only there); `MixinTargetTest` and `MixinMetadataTest` read the dev jar, because a remapped mixin names its target in intermediary (`net/minecraft/class_â€¦`), which cannot be resolved against the named classpath.

Evidence after the port: `.\gradlew.bat build` with JDK 25 running Gradle and a Java 21 toolchain â†’ `BUILD SUCCESSFUL`, 290 tests, 0 failed. All ten mixin targets resolve against the real 1.21.11 classes. A dedicated `runServer` boot reached `Done (3.304s)!`, logged `NusaCore initialized`, opened `world/data/nusacore-claims.db`, and loaded the claim cache; `debug.log` records eight of the ten mixins applied at class load (`PistonStructureResolver` and `ServerExplosion` were never loaded). Server-side test world was generated under `run/world`; no client was attached.

Still unverified after the port: the `/menu` screen rendering (`render(GuiGraphics, â€¦)` is compiled but no frame was drawn), packet delivery over a socket, two-player claim behavior, and the fire A/B harness. Those were already unverified at 26.2.

Server runtime for the dev world: `run/mods` now holds `voxy-0.2.16-beta+1.21.11`, `VoxyServer-1.1.5-1.21.11`, `sodium-fabric-0.8.12+mc1.21.11` (Voxy 0.2.16 hard-depends on Sodium 0.8.4â€“0.8.12, including on the server), `LuckPerms-Fabric-5.5.21` (5.5.85 declares `minecraft >=26.1`), and the built NusaCore jar. The 26.2 jars were removed. `run/eula.txt` is now `eula=true` so the test world can boot.

This file records what was checked, where the evidence came from, and what remains untested. It separates:
1. pinned build inputs,
2. API and mixin targets verified against the real 26.2 classes,
3. the survey of existing Fabric claim mods and the license constraints that apply,
4. what the automated tests prove,
5. what was observed in a bounded server smoke run,
6. what is still not verified.

## Claim menu API verification

The `/menu` implementation was checked with Microsoft OpenJDK `javac`/`javap` 25.0.1 against cached Minecraft 26.2 and Fabric API classes. `Screen` uses `extractRenderState(GuiGraphicsExtractor,int,int,float)`, not the older render signature. `GuiGraphicsExtractor` exposes fill/text/textWithWordWrap/scissor operations. Payload registration uses `clientboundPlay()` and `serverboundPlay()`, with bounded `readUtf`/`writeUtf` codecs and versioned channel names. Existing `ClaimKeys` supplies dimension and chunk coordinates; `ChunkPos` fields are private in this version. Two further corrections came from failed builds: `Minecraft` no longer holds the active screen (it lives on `Gui.screen()`/`Gui.setScreen`), and `CustomPacketPayload.createType(String)` double-prefixes a namespaced string, so payload types must be built as `new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("nusacore", "â€¦"))`.

Build evidence: `.\gradlew.bat clean build --no-daemon` with Java 25.0.1 finished `BUILD SUCCESSFUL`; 32 test suites, 282 tests, 0 failed, 0 skipped; artifacts `build/libs/nusacore-0.1.0.jar` and `nusacore-0.1.0-sources.jar`.

This is API/compile evidence only. Dedicated-server/client packet delivery, the rendered screen, GUI scales, and live permission changes require in-game verification. Existing dedicated-only server initialization is preserved; integrated-server support is not added.

## 1. Pinned build inputs

| Input | Pin | Evidence |
|---|---|---|
| Minecraft | `26.2` | `gradle.properties`, matching published Fabric metadata |
| Fabric Loader | `0.19.5` | `gradle.properties` |
| Fabric Loom | `1.18.4` | `gradle.properties`, plugin resolves offline from the Gradle cache |
| Fabric API | `0.161.0+26.2` | `gradle.properties`; module jars present in the Gradle cache |
| Fabric Permissions API | `0.7.0`, bundled | `me.lucko:fabric-permissions-api`; `Permissions.check` accepts a `CommandSourceStack` and an `Entity`, both with a boolean fallback |
| SQLite JDBC | `3.53.4.0`, bundled | `org.xerial:sqlite-jdbc`, `SQLiteConfig` pragmas used by `SqliteDataSourceFactory` |
| Java | 25 | toolchain and `options.release = 25`; test JVM Temurin 25.0.4.1+1 |
| Gradle | 9.7.1 | wrapper |
| Mixin | `0.17.4+mixin.0.8.7` (from Loader `0.19.5`), `CompatibilityLevel.JAVA_25` present | `sponge-mixin` jar in the Gradle cache; `javap` on `MixinEnvironment$CompatibilityLevel` |

Mappings: 26.2 is unobfuscated, so the build uses native Mojang names with no Yarn dependency.

## 2. API and mixin targets verified against the real classes

Every name below was read from the actual 26.2 server jar with `javap`, not from documentation or memory. This mattered: the interrupted work used `ResourceKey.location()`, which no longer exists in 26.2 and broke the build until it was changed to `identifier()`.

| Used by | Member | Verified signature in 26.2 |
|---|---|---|
| `ClaimKeys` | `Level.dimension().identifier()` | `ResourceKey.identifier(): Identifier` |
| `ClaimCommands` | `ServerPlayer.chunkPosition()` | `Entity.chunkPosition(): ChunkPos` |
| `ClaimCommands` | `CommandSourceStack.getServer()/getPlayer()` | present; `sendSuccess(Supplier<Component>, boolean)` and `sendFailure(Component)` both route to `CommandSource.sendSystemMessage` |
| `PlayerIdentityResolver` | `MinecraftServer.services().nameToIdCache().get(String)` | `Services.nameToIdCache(): UserNameToIdResolver`, `get(String): Optional<NameAndId>`, `NameAndId.id(): UUID` |
| `ServerExplosionMixin` | `ServerExplosion.interactWithBlocks(List<BlockPos>)` | `private void interactWithBlocks(List<BlockPos>)` |
| `ServerExplosionMixin` | `ServerExplosion.createFire(List<BlockPos>)` | `private void createFire(List<BlockPos>)` |
| `PistonStructureResolverMixin` | `resolve()`, fields `level`, `pistonPos`, `pushDirection`, `toPush`, `toDestroy` | `public boolean resolve()`; the four fields exist with those names |
| `FlowingFluidMixin` | `FlowingFluid.spreadTo(LevelAccessor, BlockPos, BlockState, Direction, FluidState)` | `protected` method, one place all spread funnels through |
| `FireBlockMixin` | `FireBlock.checkBurnOut(Level, BlockPos, int, RandomSource, int)` | `private void checkBurnOut(...)` |
| `FireBlockMixin` | `FireBlock.getIgniteOdds(LevelReader, BlockPos)` | `private int`; one call site, the spread loop in `tick`, and a zero there is vanilla's own "this position does not catch fire" |
| `FireBlockMixin` | the six `FireBlock.checkBurnOut` invokes and the second `ServerLevel.setBlock(BlockPos, BlockState, int)` inside `FireBlock.tick` | `tick(BlockState, ServerLevel, BlockPos, RandomSource)` is `protected`; its `BlockPos` parameter is the ticking flame, which is the spread source neither callee receives. Bytecode order in `tick`: the first `setBlock` is the flame's own age update (left alone), the second is the ignited neighbour |
| `BaseFireBlockMixin` | `BaseFireBlock.fireIgnite(Entity)` | `public static void`; the only vanilla entry point that sets an entity alight, reached from an `InsideBlockEffectType` consumer, so no callback exposes it |
| `HopperBlockEntityMixin` | `HopperBlockEntity.suckInItems(Level, Hopper)`, `getItemsAtAndAbove(Level, Hopper)` | both `public static` |
| `MinecartHopperMixin` | `MinecartHopper.suckInItems()` | `public boolean suckInItems()`; its body calls the block-hopper helper and then collects items itself, so the head injection is required |
| `DispenserBlockMixin` / `DropperBlockMixin` | `dispenseFrom(ServerLevel, BlockState, BlockPos)` | `protected` in both; `DropperBlock` overrides it, so it needs its own injection |
| `ProjectileMixin` | `Projectile.mayInteract(ServerLevel, BlockPos)`, `mayBreak(ServerLevel)`, `getOwner()` | all present |
| `ProtectionHooks` | Fabric `BlockEvents.USE_ITEM_ON` / `USE_WITHOUT_ITEM` | present in Fabric API 0.161.0; the Fabric mixin into `BlockBehaviour` reads the returned `InteractionResult` and returns it when non-null |
| `ProtectionHooks` | Fabric `UseBlockCallback`, `AttackBlockCallback`, `UseItemCallback`, `UseEntityCallback`, `AttackEntityCallback`, `PlayerBlockBreakEvents`, `ServerLivingEntityEvents.ALLOW_DAMAGE` | all present with the signatures used |

`UseBlockCallback` remains subscribed in addition to the newer `BlockEvents`, because both are present in this API version and the legacy one is still wired into `ServerPlayerGameMode`. A version that removes one of them is a compile-time break, not a silent protection gap.

## 3. Existing Fabric claim mods: survey and license constraints

Surveyed as design reference only. **No code was copied, vendored, or installed.** NusaCore is a self-contained implementation.

| Mod | Published metadata (read from the Modrinth API on the date of this document) | License | Constraint for this project |
|---|---|---|---|
| Open Parties and Claims (`thexaero/open-parties-and-claims`, Modrinth `open-parties-and-claims`) | Versions down to 26.2 listed, latest `fabric-26.2-0.33.0` published 2026-10-17; Fabric and Quilt; server required, client optional; marked beta | LGPL-3.0-only (from the repository `LICENSE`) | LGPL permits design study and even linking, but copied or derived source would carry LGPL obligations onto NusaCore. The project therefore reuses **concepts only**: chunk-key protection, per-player claim limits, trust-style exceptions, and a config surface for admins. No file, class, mixin, or data format was taken from it. |
| Claims (`qPjnInHD`, datapack/mod, Fabric among loaders, 26.2 listed) | Modrinth metadata: 26.2 supported | AGPL-3.0-or-later | Strong copyleft over the network; any reuse would force NusaCore's server code to be AGPL. Not reused at all, not even as a code reference beyond the general idea of per-player chunk claims. |

What was taken from the survey, at the level of design:

- Claims are chunk-keyed `(dimension, chunkX, chunkZ)` and protection is a memory lookup on that key. Both mods work this way; it is also what this project's own spec requires.
- A player-owned claim has a per-player cap. Both surveyed mods make the cap configurable per role; this project's cap is a single free chunk decided by the server owner, so no configuration was needed.
- Exceptions ("trust") are per player and per capability rather than a single yes/no flag. The three scopes here are deliberately small (`build`, `containers`, `use`).
- Protection failure modes are the awkward part in both mods, which is why this slice fails closed and documents its residual vectors.

What was deliberately **not** taken: party or group ownership, sub-claims, forceloading, minimap integration, client UI, the permission-node names of another mod, and any of its storage format. This project's permission nodes are its own (`nusacore.*`) and are documented individually in the README.

## 4. What the automated tests prove

Run with the local Java 25 JDK; `./gradlew test` executes them all.

| Test class | What it exercises |
|---|---|
| `ClaimServiceTest` | The real `ClaimService` over the real `ClaimStore` and `ClaimCache`, with a controllable repository: one claim per owner across dimensions, commit-before-cache, a failed create leaving the cache empty and the allowance free, a failed trust write leaving the previous trust in place, owner-only management, admin exemption and removal, scoped trust merge and removal, concurrent same-key trust updates both surviving, eight concurrent creates for one owner yielding exactly one claim, and reservation and key-gate release after failure |
| `ClaimProtectionTest` | 26 cases on the production protection decisions: fail-closed before readiness and after `unavailable()`, wilderness after a load, owner and per-scope trust, bypass, cross-border item use, explosions with and without an attributable player, piston push/pull/destroy across borders in both directions and between two claims, fluid flow across borders in both directions and between two claims, fire consumption, fire spread out of a claim in every direction, fire placed by an owner, a trusted builder, a stranger, and with no actor at all, administrator-claim fire, hopper and item positions including the documented hopper asymmetry, dispenser output across borders in both directions and between two claims, projectile owner resolution, entity damage policy, and admin claims |
| `ClaimRestartTest` | The real SQLite repository against a temporary database file: claim, scoped trust, and null expiry survive a close and reopen; the one-chunk rule still holds after a restart; unclaiming is durable; the stored row has a `NULL` expiry and the expected key; readiness is reported separately from wilderness |
| `ClaimCommandsTest` | A real Brigadier dispatcher, the real permission gate, and the real service: registration and conflict handling, default-deny, claim, second-claim refusal in another chunk and dimension, unclaim by owner and non-owner, bare and scoped trust, unknown scope, scoped and full untrust, unresolved player name, admin nodes versus bypass, admin removal, non-player source, and a command issued before storage is ready |
| `ProtectionRuntimeTest` | The session holder: an installed ready instance makes the cache authoritative; deny-all replaces it on stop |
| `ClaimStorageLifecycleTest` | Lifecycle and protection wiring: protection denies while loading and turns usable only after the load, denial after close, denial when storage never opened, and no service published after a stop |
| `MixinMetadataTest` | The packaged jar: `fabric.mod.json` declares `nusacore.mixins.json`, the config is `required` with `defaultRequire: 1` and `JAVA_25`, configured mixins equal packaged mixins, and every mixin declares a distinct `net.minecraft.*` target (read from bytecode with ASM, because Mixin's annotation has class-file retention) |
| `MixinTargetTest` | Every `@Inject`, `@ModifyVariable`, and `@Shadow` name in the packaged mixin bytecode is resolved against the real 26.2 target class on the test classpath, so a renamed member fails the build instead of failing at runtime |
| `ClaimCommandsTest` info cases | `/claim info` reports loading, wilderness, owner with trust, and admin states through the real dispatcher, and is gated by `nusacore.claim.create` |
| `MessagesTest` | Every `Messages` key has text, placeholder-bearing claim keys match the arguments the service supplies, and the claim texts contain no stray `%s` |
| `LobbyCommandTest` and the spawn tests | `/lobby` and its countdown still behave exactly as before this slice |
| `ClaimMenuViewTest` | The five-state resolution: storage not ready stays `UNKNOWN` even when a claim exists, wilderness only after readiness, own versus other, admin claims, the 64-character owner bound, and the ordering gate |
| `ClaimMenuPayloadTest` | The wire codec round-trips every status at negative coordinates, keeps the protocol version so a mismatch is detectable, bounds the dimension and owner fields, rejects an invalid status byte, and keeps the close request at a fixed size |
| `ClaimMenuRuntimeCommandTest` | The real `/menu` registration through a real Brigadier dispatcher: name and arity, no-provider default deny, an explicit denial, a conflict with another mod's command, and console being refused after the permission gate |
| `MenuOpenThrottleTest` | The reopen window: first request allowed, repeats refused inside the window without extending it, per-player windows, disconnect forgetting, and clearing on stop |
| `ClaimMenuInboundTest` | The client decision order: a replaced session and a foreign protocol version are refused before the ordering gate can move |

Total on the final run: 276 tests, 0 failures, 0 errors, 0 skipped, across 32 suites.

These tests use the production classes for every decision. They do not create a `ServerPlayer`, a `ServerLevel`, or a live connection, so they cannot prove that a vanilla code path calls into a callback or that an injection applies at runtime.

## 5. Bounded server smoke run

A dedicated server was started from a temporary directory with the built mod and Fabric API, and stopped before the EULA gate. It reached the normal EULA notice, loaded the mod, and logged the NusaCore initializer line without a mixin or class-loading error. No EULA was accepted, so no world was generated, no claim command ran, and no configuration file was produced. This is evidence that the mod loads and that its mixin config parses; it is not evidence that the mixins apply or that protection works live.

That run's `debug.log` does record `Mixing <Mixin> from nusacore.mixins.json into net.minecraft.â€¦` for seven of the nine mixins present at the time, so their targets were found and transformed at class load. `PistonStructureResolverMixin` and `ServerExplosionMixin` do not appear because those classes were never loaded during startup. The fire slice afterwards added a tenth mixin and two more injections into `FireBlockMixin`; none of those has been observed applying, because that log predates them. The same log carries `Compatibility level JAVA_25 specified by nusacore.mixins.json is higher than the maximum level supported by this version of mixin (JAVA_13)` at DEBUG level; the next line sets the level to `JAVA_25` anyway, so it is a metadata note, not a skipped mixin. Mixins being applied is still not evidence that any protection callback fires during play.

## 6. Not verified

- **Mixin application at runtime.** Seven of the nine mixins in the last server log are recorded as applied; `PistonStructureResolver` and `ServerExplosion` were never loaded, and the fire slice's two extra `FireBlockMixin` injections plus `BaseFireBlockMixin` are newer than that log, so none of them is proven. A renamed target would fail the server start (that is the point of `required`), but a target that still exists and no longer matters would not fail anything. Confirm on the first live start by checking that the server starts and by running the indirect-vector items in the README checklist.
- **Any live two-player behavior**: every item in the README manual checklist is unverified.
- **LuckPerms grants.** The exact `lp` commands in the README have not been run against a live LuckPerms install. The permission gate itself is exercised in tests through the Fabric Permissions API.
- **Client runtime and connections.** The payload channels, the protocol-version handshake, and the screen are compiled and their decision logic is unit-tested, but no packet has crossed a socket and no frame has been rendered. The receiver's `client.execute` hop, the throttle in front of `ServerPlayNetworking.send`, and the owner-name lookup for an online player all need a live client and a second account.
- **Crafty deployment.** No deployment or panel integration was performed.
- **Residual vectors** listed in the README: falling blocks, mob block breaking that bypasses block events, and modded automation.
- **PvP.** Damage to players is intentionally not restricted by claims; no live PvP test was run because there is no PvP rule to test.
