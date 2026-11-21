# Compatibility evidence

## Port to Minecraft 1.21.11

The target was moved down from 26.2 to 1.21.11. Build inputs now: Minecraft `1.21.11`, Fabric Loader `0.20.1`, Fabric Loom `1.19.3` (Gradle 9.8.2, plugin id `net.fabricmc.fabric-loom-remap`), Fabric API `0.141.6+1.21.11`, Java 21 (`--release 21`), Mixin `JAVA_21`, Fabric Permissions API `0.6.1` (0.7.0 is a Java 25 class file and cannot be read by a Java 21 compiler), SQLite JDBC `3.53.4.0`. 1.21.11 is obfuscated, so the build applies `loom.officialMojangMappings()`; the sources still use native Mojang names.

Compile-level changes the port forced, each confirmed by a compiler error rather than assumed:

| Area | 26.2 | 1.21.11 |
|---|---|---|
| Networking registry | `PayloadTypeRegistry.clientboundPlay()/serverboundPlay()` | `playS2C()/playC2S()` (Fabric API networking 5.1.6) |
| World data path | `LevelResource.DATA` | not present; `LevelResource.ROOT.resolve("data")` |
| Chunk coordinates | `ChunkPos.x()/z()` | public fields `x`/`z` |
| Screen render | `extractRenderState(GuiGraphicsExtractor, …)`, `gui.screen()`, `gui.setScreen` | `render(GuiGraphics, …)`, `client.screen`, `client.setScreen` |
| Screen text | `graphics.text` / `textWithWordWrap` | `drawString` / `drawWordWrap` |
| Candle blocks in the hazard test | `Blocks.DYED_CANDLE.red()` | `Blocks.RED_CANDLE` |

`ResourceKey.identifier()` and `Level.dimension()` kept their 26.2 shape in 1.21.11, so no change was needed there.

Test wiring changed for remapping: `jar` is now the unremapped dev jar and `remapJar` the distributable. `BootstrapMetadataTest` reads `remapJar` (Loom injects the nested-jar list only there); `MixinTargetTest` and `MixinMetadataTest` read the dev jar, because a remapped mixin names its target in intermediary (`net/minecraft/class_…`), which cannot be resolved against the named classpath.

Evidence after the port: `.\gradlew.bat build` with JDK 25 running Gradle and a Java 21 toolchain → `BUILD SUCCESSFUL`, 290 tests, 0 failed. All ten mixin targets resolve against the real 1.21.11 classes. A dedicated `runServer` boot reached `Done (3.304s)!`, logged `NusaCore initialized`, opened `world/data/nusacore-claims.db`, and loaded the claim cache; `debug.log` records eight of the ten mixins applied at class load (`PistonStructureResolver` and `ServerExplosion` were never loaded). Server-side test world was generated under `run/world`; no client was attached.

Still unverified after the port: the `/menu` screen rendering (`render(GuiGraphics, …)` is compiled but no frame was drawn), packet delivery over a socket, two-player claim behavior, and the fire A/B harness. Those were already unverified at 26.2.

Server runtime for the dev world: `run/mods` now holds `voxy-0.2.16-beta+1.21.11`, `VoxyServer-1.1.5-1.21.11`, `sodium-fabric-0.8.12+mc1.21.11` (Voxy 0.2.16 hard-depends on Sodium 0.8.4–0.8.12, including on the server), `LuckPerms-Fabric-5.5.21` (5.5.85 declares `minecraft >=26.1`), and the built NusaCore jar. The 26.2 jars were removed. `run/eula.txt` is now `eula=true` so the test world can boot.

This file records what was checked, where the evidence came from, and what remains untested. It separates:
1. pinned build inputs,
2. API and mixin targets verified against the real 26.2 classes,
3. the survey of existing Fabric claim mods and the license constraints that apply,
4. what the automated tests prove,
5. what was observed in a bounded server smoke run,
6. what is still not verified.

## Claim menu API verification

The `/menu` implementation was checked with Microsoft OpenJDK `javac`/`javap` 25.0.1 against cached Minecraft 26.2 and Fabric API classes. `Screen` uses `extractRenderState(GuiGraphicsExtractor,int,int,float)`, not the older render signature. `GuiGraphicsExtractor` exposes fill/text/textWithWordWrap/scissor operations. Payload registration uses `clientboundPlay()` and `serverboundPlay()`, with bounded `readUtf`/`writeUtf` codecs and versioned channel names. Existing `ClaimKeys` supplies dimension and chunk coordinates; `ChunkPos` fields are private in this version. Two further corrections came from failed builds: `Minecraft` no longer holds the active screen (it lives on `Gui.screen()`/`Gui.setScreen`), and `CustomPacketPayload.createType(String)` double-prefixes a namespaced string, so payload types must be built as `new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("nusacore", "…"))`.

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

That run's `debug.log` does record `Mixing <Mixin> from nusacore.mixins.json into net.minecraft.…` for seven of the nine mixins present at the time, so their targets were found and transformed at class load. `PistonStructureResolverMixin` and `ServerExplosionMixin` do not appear because those classes were never loaded during startup. The fire slice afterwards added a tenth mixin and two more injections into `FireBlockMixin`; none of those has been observed applying, because that log predates them. The same log carries `Compatibility level JAVA_25 specified by nusacore.mixins.json is higher than the maximum level supported by this version of mixin (JAVA_13)` at DEBUG level; the next line sets the level to `JAVA_25` anyway, so it is a metadata note, not a skipped mixin. Mixins being applied is still not evidence that any protection callback fires during play.

## 6. Not verified

- **Mixin application at runtime.** Seven of the nine mixins in the last server log are recorded as applied; `PistonStructureResolver` and `ServerExplosion` were never loaded, and the fire slice's two extra `FireBlockMixin` injections plus `BaseFireBlockMixin` are newer than that log, so none of them is proven. A renamed target would fail the server start (that is the point of `required`), but a target that still exists and no longer matters would not fail anything. Confirm on the first live start by checking that the server starts and by running the indirect-vector items in the README checklist.
- **Any live two-player behavior**: every item in the README manual checklist is unverified.
- **LuckPerms grants.** The exact `lp` commands in the README have not been run against a live LuckPerms install. The permission gate itself is exercised in tests through the Fabric Permissions API.
- **Client runtime and connections.** The payload channels, the protocol-version handshake, and the screen are compiled and their decision logic is unit-tested, but no packet has crossed a socket and no frame has been rendered. The receiver's `client.execute` hop, the throttle in front of `ServerPlayNetworking.send`, and the owner-name lookup for an online player all need a live client and a second account.
- **Crafty deployment.** No deployment or panel integration was performed.
- **Residual vectors** listed in the README: falling blocks, mob block breaking that bypasses block events, and modded automation.
- **PvP.** Damage to players is intentionally not restricted by claims; no live PvP test was run because there is no PvP rule to test.
