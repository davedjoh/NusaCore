# Combined checkout audit — 2026-11-23

Worktree `D:\mods\NusaCore\.slim\worktrees\nusacore-combined`, branch `downgrade-1.21.1-combined`,
HEAD `f849d01`, large uncommitted tree (both lanes plus the shop lane). Nothing was committed, reset,
checked out, stashed or cleaned. No Java, test, config or schema file was changed. All counts below
come from the files themselves, not from earlier reports.

## 1. Build and full suite

- `.\gradlew.bat test --rerun-tasks --console=plain` and `.\gradlew.bat build` both end in
  `BUILD SUCCESSFUL` with `JAVA_HOME=~/.gradle/jdks/jdk-21.0.12.1+1`.
- Recounted from `build/test-results/test/*.xml` (73 files): **tests 624, failures 0, errors 0,
  skipped 0**.
- Artifacts `build/libs/nusacore-0.2.3.jar` (13,844,579 bytes) and `nusacore-0.2.3-sources.jar`;
  `gradle.properties` has `version=0.2.3`.
- The jar contains both lanes' classes (`ShopScreen`, `ClaimMenuScreen`, `ShopMenuRuntime`,
  `QuestSignalRuntime`, `ShopService`) and both mixin configs.
- One dedicated `runServer` boot reached `Done (1.505s)!` and logged `Shop is active: 16 item(s)
  priced, bulk threshold 16 units`, `Shop storage is ready: 0 stored price row(s)`, `Quest config
  config/nusacore-quests.json applied 3 of 3 quest(s)`, `Claim cache loaded 0 claim(s) and is ready`
  and `Scrip storage loaded 0 wallet(s)`. The server JVM was then stopped; port 25565 is free and no
  server process remains. The only startup errors are the loader's expected class probes for
  optional/client-only classes (`HorseManagement`, `BufferBuilder`, client `Screen`).

## 2. Did either lane break the other?

- **Packaging and wiring: no.** One server entrypoint (`NusaCore.java:11`) calls one registration
  method (`NusaCoreServer.java:52-102`): one `CommandRegistrationCallback` (`:69-78`), one install
  for each of six storage lifecycles (`:86-91`), and two payload registries that are separate and
  idempotent (`ClaimMenuProtocol.java:32-40`, `ShopProtocol.java:22-27`). No command, payload type
  or event hook is registered twice.
- **Shared database: safe by construction.** All six economy lifecycles point at one file
  (`EconomyDatabase.java:15`), each over its own connection. WAL plus a 5 s busy timeout
  (`SqliteDataSourceFactory.java:28,37-40`) serialises cross-module writes, and each module migrates
  inside a transaction (`GuildSchema.java:107`, `QuestSchema.java:143`, `ShopSchema.java:82`,
  `TaxSchema.java:98`).
- **Runtime state: one lane does break the other.** The shop/quest/tax/guild lanes write the shared
  wallet directly, but the currency lane keeps a separate in-memory balance map that nothing
  invalidates. See §7.1: after a sale or a quest/tax/guild debit, `/scrip` and the sidebar keep
  showing the old balance.

## 3. Messages vs MessageText, and hard-coded player text

- `Messages.java`: **187 constants**, 187 distinct names, 187 distinct values. (`:69` declares two
  constants on one line, which is why a naive line count reports 184.)
- `MessageText.java`: **187 `Map.entry` rows**, 187 distinct keys, set-equal to `Messages`: nothing
  missing, nothing extra, no duplicate constant name or duplicate string value.
- `ClaimMenuText.java` is a deliberate second central table for the client menu and sidebar
  (its `RESULTS` map is keyed by `Messages` constants), so `Component.literal` at
  `ClaimMenuRuntime.java:84,88` still renders centralised text. Not a defect.
- **Hard-coded player-facing text that bypasses both tables:** `ShopScreen.java:41` (`"Toko"`),
  `:144` (`"Scrip: "`), `:151-152`, `:154`, `:168`, `:199`, `:208` (`"Jual"`), `:221-225`,
  `:230-231`. The shop screen is the only screen with inline copy; `ShopNpc.java:61` only applies a
  name passed in from `ShopMenuRuntime.KEEPER_NAME`.

## 4. Permission nodes that gate nothing

- 31 nodes are declared in `PermissionNodes.java`; **all 31 are read in an enforcement path**. The
  single-reference nodes are real checks: `HUD_VIEW` (`ClaimHudRuntime.java:57`), `HORSE_CAP_EXEMPT`
  (`HorseCap.java:84`), `REVIVAL_EXEMPT` (`RevivalFee.java:73,99`), and `CURRENCY_BALANCE`
  (`ClaimHudRuntime.java:82`), which decides whether a balance is put in the payload at all.
- Nine further `nusacore.*` strings in `docs/luckperms-setup.md:598-607` are labelled
  "Proposed; not implemented", so they are not dead grants. No declared node was found that gates
  nothing.

## 5. False README and docs claims

| Where | Claim | Fact | Action |
|---|---|---|---|
| `README.md:457` | artifact `build/libs/nusacore-0.2.0.jar` | `nusacore-0.2.3.jar` | fixed |
| `README.md:470` | "**596 tests** across 69 suites" | 624 tests, 73 suites | fixed |
| `README.md:470` | "**32** NusaCore mixin targets" | 34 in `nusacore.mixins.json`, plus 1 optional in `nusacore.icys.mixins.json` | fixed |
| `README.md:95` | "Not implemented here: ... cross-dimension billing" | Nether/End claims are billed at the belt floor (`README.md:261,450,474`; `docs/tax-setup.md:114-119`) | fixed to "cross-dimension pricing rules" |
| `README.md:5` | implemented-code list omits the shop | shop section `README.md:113-131` and the code exist | fixed |
| `docs/compatibility.md:28` | "32 mixins are configured" | 34 in the main config | fixed |
| `README.md:392` | "every player-facing line comes from `core/message`" | false for `ShopScreen` (§3) | reported; the fix is code, not text |
| `README.md:445` | step 46 expects `/scrip` to match after "Jual" | it will not, because of §7.1 | reported; the test is right and the code is wrong |
| `README.md:15` | launch scope omits `/shop` and calls "dynamic pricing" non-launch, while the bulk penalty is dynamic | contradiction needs a product decision | reported, not edited |
| `docs/compatibility.md:11,13` | 473 tests / 54 suites / `0.2.0` jar / 32 mixins | historical result table | reported only |
| `docs/compatibility.md:57` | "29 of the 32" mixins in one boot log | describes that older log | reported only |
| `docs/tax-invoice.md:7` | asset curve direction undecided; transport mechanism undecided | `TaxPolicy.java:29-31` records the direction as confirmed 2026-11-23; transport is the revival fee (`docs/tax-setup.md:3`, `docs/guild-quest-planning.md:574-580`) | reported only (dated draft, already amended at `:26`) |

## 6. Suspended claims, and Nether/End billing

### 6.1 Can a suspended claim be released?

**No.** `ClaimService.unclaimPlayer` refuses while the tax view reports a positive debt
(`ClaimService.java:246-250` → `Messages.CLAIM_UNCLAIM_ARREARS` with the amount). The command and the
menu both go through that method (`ClaimCommands.java:287`, `ClaimMenuActions.java:167`). An *unknown*
debt (tax storage down) permits release by design (the `OptionalLong` contract documented at
`TaxService.java:156-169`), and the invoice rows survive the release, so the chunk is billed again
(`docs/tax-setup.md:105-109`).

### 6.2 Can a suspended claim be trusted?

**Yes.** The suspension predicate is a constructor dependency of `ClaimService`
(`ClaimService.java:69-72`) but is consulted only on read paths (`:99,117`). `trust` (`:273`) and both
`untrust` overloads (`:310,322`) check key, owner and permission and then commit; they never ask
whether the claim is suspended, and `ClaimMenuActions.java:291` likewise offers `TRUST`/`UNTRUST`
regardless of suspension. A trusted player gains nothing while suspended, because protection denies
everyone without `nusacore.admin.bypass` (`SuspensionRuntime` javadoc; `ProtectionHooks`), but the
state is inconsistent with the rule that a suspended claim cannot be changed.

### 6.3 Are Nether and End claims really billed, and at which key?

**Yes.** `TaxCandidateSource.collect` prices every player claim (`TaxCandidateSource.java:91-98`):
`ringPriced` is only the Overworld, everything else is `TaxableObject.Pricing.BELT`
(`TaxableObject.java:51-52` rejects BELT for anything but an asset). The BELT figure is
`assetTaxBeltPrice` (`TaxConfig.java:43,80` → `TaxPolicy.beltPrice`), the same key README step 51
expects. Proven by `TaxCandidateSourceTest.java:47-52` for both the Nether and the End.

## 7. Seam defects

### 7.1 The wallet cache is never invalidated by the other economy modules (functional)

`CurrencyService` keeps `balances` in memory (`CurrencyService.java:21`), fills it only on load
(`:68`) and on its own `apply` completion (`:130`), and reads it cache-only (`:94-99`). Every other
module writes the same `currency_wallets` rows through its own repository in its own transaction:
`SqliteShopRepository.java:204-216`, `SqliteQuestRepository.java:723-725`,
`SqliteTaxRepository.java:472-477`, `SqliteGuildRepository.java:486-491`. None of them touches
`CurrencyService`.

Consequences, all player-visible:

- `/scrip` reads the stale cache (`ScripCommands.java:90`).
- The sidebar reads the stale cache (`ClaimHudRuntime.java:95`).
- The shop header reads the stale cache (`ShopMenuRuntime.java:188-192`), and the post-sale
  `refresh` (`:310-311`) re-sends that same stale value, so the balance label does not move after a
  sale. The chat line still shows `outcome.balanceAfter` (`ShopService.java:228-229`), so the two
  disagree.
- The same holds after a quest reward, a tax payment and a guild purchase.

No test covers this: `CurrencyServiceTest` exercises only that service, and `ClaimHudRuntimeTest`
wires a private repository (`ClaimHudRuntimeTest.java:32`). Suggested fix: route those four modules'
wallet legs through `CurrencyService.apply`, or add an explicit cache-invalidate/refresh call after
each commit and extend the tests to assert the cache sees the new balance.

### 7.2 The optional mixin target is never verified (coverage)

`MixinTargetTest` resolves only `nusacore.mixins.json` (`MixinTargetTest.java:41`). The 35th target,
`HorseManagementMixin` in `nusacore.icys.mixins.json` (`required: false`, referenced from
`fabric.mod.json:14-16`), is outside the check, so a rename in the horse mod would surface only at
runtime. In the audit boot the horse mod was not installed (`icy.betterhorses.net.HorseManagement`
was absent), so the mixin was not applied at all. Either add the optional config to the test's
optional path or state the gap in `docs/compatibility.md`.

### 7.3 A dead config file ships in the dev run directory (config)

`run/config/nusacore-transport.json` still exists although no code reads it; it was retired when
GQ-072 replaced GQ-071 (`docs/guild-quest-planning.md:617,697`; the only other hits are prose and
comments). Delete it from the server directory, or add a startup warning if it is present.

### 7.4 The startup log describes only the first slice (observability)

`NusaCore.java:12-13` logs "NusaCore initialized: /lobby enabled, claim storage opens with the
server", which no longer describes a build with guilds, quests, tax and a shop. The other modules log
their own lines, so this one is merely misleading.

### 7.5 The shop screen duplicates the message layer (maintainability)

`ShopScreen.java` (lines in §3) is the only screen that invents its own copy. The other screens read
`ClaimMenuText`; the shop should get the same table so its Indonesian strings are in one place and
the README's "every player-facing line" rule becomes true.

## Checks not performed

- No client was launched, so the shop screen, the ported menu rendering and the HUD were not seen.
- No live LuckPerms grants, no two-player run, and none of the manual checklist items in
  `README.md:392-478` were executed.
- Mixin application was not re-read from a live log for the optional horse mixin.
