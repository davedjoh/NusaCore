# The /menu pages

`/menu` is the mod's front door: one frame, seven pages, one rail. This note is the contract for that frame and for the
pages that are not the land under the player. It replaces the earlier two-page plan in this file, which proposed a
single `guild_menu_v1` channel for Guild and Quest only.

## The frame

| Part | Where | What it is |
|---|---|---|
| rail | left column | the player card, then one row per page |
| content | right of the rail | the page itself |
| strip | under the content | the last result or refusal, always in the same place |
| footer | bottom | key hints and sync state |

The rail replaced four horizontal tabs because the menu now carries seven pages, and because a rail has room to show a
count beside each page — members, quests, unpaid invoices. The strip exists for one reason: a result must never be
appended to the content and scrolled into view, because that moves the page a player is reading. `MenuLayoutTest` walks
six viewports and fails if any part leaves the panel or the rows overlap.

Rail pages, in order: **Klaim**, **Quest**, **Guild**, **Profil**. `LAND`, `ACCESS` and `TAX` keep their ordinals
because the claim channel and the tax strip use them, but they are not rail rows: the claim detail and the tax summary
live inside the Klaim page.

## Two channels, one screen

`LAND` and `ACCESS` describe one chunk and travel on the claim channel (`nusacore:claim_menu_v3`), which is unchanged.
The other five describe something else and travel on `nusacore:panel_v1`:

```
PanelPayload
  protocolVersion : int      must equal PANEL_PROTOCOL_VERSION
  menuId          : long     > 0, ties a result to the screen that asked
  revision        : long     > 0, bumps on every committed change and on every page switch
  page            : byte     PanelPage ordinal
  readiness       : byte     0 ready / 1 loading / 2 unavailable / 3 denied
  section         : only the one the page names
```

The payload carries **only** the section its page names, so a guild page never ships quest rows and a tax page never
ships a member list. Every list is bounded and every string clipped before it goes on the wire.

| Section | Fields |
|---|---|
| `Guild` | name, description, memberCount, memberCap, viewerRole, createdAt, members (24), invites (8), directory (24), createPrice, createEnabled, renamePrice, describePrice, balance |
| `Quest` | points, rows (32): title, scope, kind, target, progress, reward chip, completed, guild |
| `Tax` | arrears, autodebit, suspendedClaims, invoices (16): kind, label, amount, due, overdue |
| `Claims` | allowance, rows (8): dimension, chunk, createdAt, trusted, arrears, suspended |
| `Profile` | name, nusaId, guild, balance, claimedBlocks, freeBlocks, payEnabled, payees (4): name, nusaId, guild, playerId |

A quest row's progress is capped at its target before it is encoded, so a stale row can never read 7/5 — the record
refuses to be constructed that way.

## Actions

`PanelAction` is the guild, tax, claim and profile intent set: `GUILD_CREATE`, `GUILD_INVITE`, `GUILD_ACCEPT`,
`GUILD_LEAVE`, `GUILD_KICK`, `GUILD_TRANSFER`, `GUILD_RENAME`, `GUILD_DESCRIBE`, `GUILD_DISBAND`, `TAX_PAY`,
`TAX_AUTODEBIT_ON`, `TAX_AUTODEBIT_OFF`, `CLAIM_NEW`, `CLAIM_RELEASE`, `CLAIM_TRUST`, `CLAIM_UNTRUST`, `PAY_SEND`.
Each request carries `menuId`, `revision`, `requestId`, the action and one target (a player name, a guild name, new
text, or `name|playerId|amount` for a payment). The payment target pins the payee's UUID, so a name reused between the
snapshot and the click cannot redirect the Scrip.

The Profil page offers a payment only for an online player: its rows come from the server's player list, and the
`PAY_SEND` handler re-reads the target and the balance before the write. The page never decides a price or a balance
itself; when the viewer lacks `nusacore.currency.pay` the server sends `payEnabled = false` and the client draws no
button.

Results arrive on `nusacore:panel_action_result_v1`, separately from the claim result payload, so a guild action can
never consume the claim screen's pending request. The sentence is rendered from `PanelText`, which is Indonesian and
walks the `GuildResult.Status` and `TaxResult.Status` enums — a status nobody translated fails `PanelTextTest` rather
than reaching a player as a raw key.

Rules carried over from the claim screen:

- **No optimistic view.** The page shows the result only after the committed change arrives as a new snapshot.
- **Paid actions name the price first.** `GUILD_CREATE`, `GUILD_RENAME` and `GUILD_DESCRIBE` show the configured price
  before the click; with creation not configured the create button is **absent**, not disabled.
- **Destructive actions ask once.** Disband and transfer take a second press, and the row says so.
- **No new permission nodes.** The panel checks exactly the nodes the commands check; the role decides whether an
  action applies to the viewer.

Two rules come from defects this page had in its first draft:

- **A drawn control is the clickable control.** Each control registers its rectangle and its action while it is drawn,
  and a click is matched against that list. The first version recomputed a row's `y` in the click handler and got it
  wrong twice: the accept button was drawn twenty pixels below its hitbox, and the kick button was not clickable at
  all. Nothing is clickable that was not drawn.
- **An older server is told apart from a broken page.** The client checks `canSend` for both panel channels before it
  sends anything; a server that predates the channel shows "belum mendukung halaman ini" instead of receiving a
  payload it would disconnect over.

Closing the screen also ends the panel session: the shared menu sends the claim close request, and the claim side
notifies the panel runtime. Without that the server would keep pushing a snapshot every second for the rest of the
session.

## What this slice does not do

- **No counts on the rail.** The approved design put a count beside each page (members, quests, unpaid invoices, the
  last one red when it is overdue). The frame has nowhere to get those numbers before a page has been opened: the
  payload describes one page at a time. The clean fix is a small `counts` block carried with every page snapshot, or a
  separate summary packet sent when the menu opens. Not built yet.
- **The balance is sent but not drawn.** `Guild.balance` is on the wire and `PanelText` has no reader for it; the
  header shows the page title only, where the design showed a Scrip chip.
- **No claim expiry on the Klaim page.** `PanelPayload.Claim` carries creation time, not `expiresAt`, so even after an
  expiry policy exists the page would need a field before it could show one.
- No guild treasury, guild tree, GP spending, or referral state — those decisions are still open (GQ-016, GQ-020).
- No quest acceptance or cycle reset; the engine has no cycle yet (the column exists and is always 1).
- No admin quest editor in the panel. Quest definitions stay command-created (GQ-005).
- The shop is not a page. It stays behind the keeper's right click, by decision.

## Verification that is still required

Unit tests cover the payload bounds, the section-per-page rule, the progress cap, the action gate matrix, the rail
geometry and every result sentence. They cannot show that the pages render, that a two-player invite arrives, or that
a paid rename charges exactly once. Those belong to the two-player checklist, in the same PASS / FAIL / UNVERIFIED
form the rest of the project uses.
