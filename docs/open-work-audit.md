# Open-work audit — 2026-11-25

What is actually left in `nusacore-combined`, found by reading the tree and running it, not by memory. The earlier
`combined-audit.md` checked the combination; this one looks at the whole mod after the `/menu` rebuild and the pricing
fix, and separates **defects**, **design gaps**, and **things only a client can settle**.

Everything below was checked against the files named. Where a claim is about behaviour, the command that showed it is
given.

## How this was run

| Check | Result |
|---|---|
| `.\gradlew build` | BUILD SUCCESSFUL |
| Test suite | **683 tests / 81 suites, 0 failed** |
| Dedicated server boot | `Done (1.390s)`, shop 40 items, quests 3/3, claim cache ready, no NusaCore ERROR |
| Port after stop | 25565 released |
| TODO / FIXME / HACK in `src` | none |
| `System.out`, `printStackTrace` | none |
| Payload types vs registrations | 15 declared, 15 registered |
| Permission node constants | 31 declared, 31 referenced |
| `Messages` constants vs `MessageText` rows | 206 = 206, set-equal (three names are declared across two lines; a one-line regex misses them) |

## Defects fixed during this audit

These were real and are now closed. They are listed because the same class of mistake is worth recognising.

1. **The guild page's buttons did not line up with their hitboxes.** Drawing and hit-testing each recomputed a row's
   `y` independently. The invite-accept button was drawn about twenty pixels below its clickable area, and the kick
   button was drawn but not clickable at all (`content.y() + 13 + 4 + 44 + 2 + 14` against a card that returned
   `+48`). Fixed by drawing and registering a control in one pass: `PanelPages` keeps a list of `Target(rect, action)`
   rebuilt every frame, and a click is matched against it. Nothing is clickable that was not drawn.
2. **The guild directory was hidden behind the creation price.** A player with no guild saw no directory on a server
   that had not priced creation — the page's main content, gated on an unrelated value.
3. **A free guild could not be created from the menu.** `GuildConfig` accepts `creationPrice: 0`, and `createEnabled()`
   then requires only a member cap, but the panel showed the button only when the price was `> 0`. The payload now
   carries `createEnabled` beside `createPrice`.
4. **There was no invite button.** `PanelAction.GUILD_INVITE`, the server handler and the form hint all existed, but
   nothing opened the form. The owner's action row now has `Undang` next to `Kelola`.
5. **A newer client talking to an older server would be disconnected.** `PanelClient` sent `PanelRequest` without
   checking whether the server registered the channel. Vanilla encodes a custom payload against the registered types;
   an unknown type fails in the encoder and closes the connection. Both sends are now behind `canSend`, and the page
   says "belum mendukung halaman ini" instead. This mattered because the live server runs build 3 (`d080b1b4`), which
   predates the channel.
6. **Closing the menu did not end the panel session.** The server pushed a snapshot every second for the rest of the
   session. `ClaimMenuActions.close` now ends it, because the screen is one screen.
7. **Player-facing text in client code.** `"Nama pemain"`, `"chunk "`, `"Dibuat "`, `"Enter simpan · Esc batal"` and
   `"%s anggota"` lived in `PanelPages`/`ClaimMenuScreen`, against the rule that player text belongs in
   `core/message`. They are now `PanelText` constants.
8. **`/claim info` printed raw UUIDs** for the trusted list (`ClaimCommands`). It now resolves names through the
   online player, then the profile cache, then the id — `server/PlayerNames`, shared with the panel.
9. **Dead copy and dead code.** Six unused `PanelText` constants and `PanelRuntime.dueLabel` (superseded by the
   client's own) removed. The founded date and the member cap now share the guild card's third line, so
   `createdAtEpochSecond` is no longer sent and ignored.

## Open defects, ranked

### P1 — wrong or missing where the feature already claims to work

1. **The rail has no counts.** The approved design put a number beside each page (members, quests, unpaid invoices —
   the last in red when overdue). The frame has no source for those numbers: `PanelPayload` describes one page at a
   time. Fix shape: a small `counts` block on every page snapshot (four bytes, `-1` for "not allowed"), or a
   `panel_summary_v1` packet sent when the menu opens. Not built.
2. **`Guild.balance` is sent and never drawn** (`PanelRuntime:214` computes it, no client reader). The design showed a
   Scrip chip in the header; the header shows the page title only. Same class: data on the wire, no UI.
3. **Claim flags are dead code.** `ClaimFlags` is parsed, stored and round-tripped (`Claim.java:83`, `ClaimCodec`,
   `SqliteClaimRepository`) but no rule declares or reads a flag, and `withFlags` is never called. Either build the
   first flag (`keep_items`, `allow_visitors`) or remove the field until one exists; today it is schema weight with no
   behaviour.
4. **The one-claim allowance is a literal in several places.** `ClaimService` enforces "one player-owned chunk
   globally" by scanning ownership; `PanelRuntime:175` hard-codes `int allowance = 1`; `ClaimMenuText.claimSlot` and the
   Tanah page assume the same. The number is a product decision, but it should live in one constant (or the claim
   config) so a change cannot leave the panel lying.
5. **Expiry exists everywhere except the UI.** The column, the index, the codec, the claim menu payload and
   `ClaimMenuActions:276` all carry `expiresAt`; `ClaimMenuScreen` hard-codes `EXPIRY_UNSET` ("belum diatur"), and
   `PanelPayload.Claim` has no expiry field at all. Honest today because no policy sets one, but the moment one does the
   Tanah page will keep saying "belum diatur".
6. **The Pajak autodebit switch is narrower than its label.** The toggle writes `TaxKind.ASSET` only, while the row
   reads "Potong otomatis dari saldo" without naming which tax. Clan tax has its own switch under `/tax autodebit
   clan`. Label it, or make the page own both.
7. **The panel pushes a snapshot every second per open menu** (`REFRESH_INTERVAL_TICKS = 20`), whether or not anything
   changed. The claim runtime sends only on change. Correct, but it is the mod's largest steady-state packet source
   once a few players keep the menu open; a revision check would cut it to zero when idle.

### P2 — decisions and measurements, not bugs

8. **No ledger aggregation.** `CurrencyReason` rows are written for every faucet and sink, but nothing sums them, so
   "read the ledger after launch and tune" cannot be done yet. A read-only `/scrip audit` (per reason, per day) is the
   missing instrument. This blocks every later economy decision that depends on data.
9. **The bulk threshold is per sale** (GQ-079, open). Selling exactly sixteen units repeatedly never raises the
   penalty. Closing it needs fractional Scrip, a units-sold counter with a window, or a price level — undecided.
10. **Quests have no cycle.** The column exists and is always 1; no acceptance step, no reset. A player completes each
    shipped quest once and has nothing left.
11. **Tanah/Akses can still scroll** (`ClaimMenuScreen:837`), against the "never scroll" rule the owner set for menus.
    It is kept as a safety valve so an overflowing page is reachable; the honest fix is to make the page fit and then
    delete the scroll path.

## Not started (blueprint, with the user's own ordering)

| Item | State |
|---|---|
| Auction / market | deferred by the user; the no-fee rule (GQ-060) stays for when it comes |
| Scrip transfer | **required** (GQ-077), prerequisite for the market slice; syntax, node, limits, online-only undecided |
| Listing anti-spam | rule agreed (GQ-076), quantitative, parameters designed with the auction |
| Unsold/expired items return to the seller | agreed (GQ-078); the return path is open |
| Guild tree, GP spending, referrals, company tax | not started |

## Unverified — only a client can settle

The suite proves the payload bounds, the section-per-page rule, the action gate matrix, the geometry and the copy. It
cannot prove any of the following, which belong to the two-player checklist:

- the six pages render, and the rail still holds six rows at 320×240;
- a two-player invite arrives and the invited player's page updates;
- a paid rename charges exactly once and the balance on screen follows;
- the shop screen, the HUD and the sidebar look and behave as designed;
- live LuckPerms grants, and the optional horse mixin (that mod is absent from the dev run).

## One compatibility note

`nusacore:panel_v1` gained a `createEnabled` field during this audit. The project rule is that a layout change means a
new channel name; that rule protects clients already deployed. This channel has never been in a shipped jar — build 3
(`d080b1b4`) predates the panel entirely — so the layout was changed in place. Once a build carrying it is deployed,
the rule applies to it as it does to every other channel.
