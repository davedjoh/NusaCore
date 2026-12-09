# The /menu pages

`/menu` opens the book restored from 0.3.6. Its bookmarks are **Klaim**, **Quest**, **Kontrak**, and **Guild**, in that
order. Klaim includes the tax strip. The 0.4.0 Profil bookmark is no longer shown; `/pay` and `/nusaid` still work in
chat. Kontrak has three internal tabs — **Papan**, **Kontrakku**, **Pasang** — because the contract board is one page's
worth of work, not a fourth quest list.

## The frame

| Part | Where | What it is |
|---|---|---|
| portrait | left page when wide enough | the player card |
| bookmarks | right edge | one per visible page |
| content | right page, or the only page in a narrow window | the page itself |
| strip | under the content | the last result or refusal, always in the same place |
| footer | bottom | key hints and sync state |

The result strip stays in place rather than moving the content after an action. `MenuLayoutTest` checks that the book
and its bookmarks fit the supported viewports.

## Two channels, one screen

The claim channel (`nusacore:claim_menu_v3`) opens the book and supplies its menu ID. `nusacore:panel_request_v2` asks
for a page in that same book, carrying its `menuId`, the protocol version, and the requested page. The server does not
create a second session ID on request. The snapshot wire format remains `nusacore:panel_v1`. Update both client and
server to 0.4.1 for the new request channel.

```
PanelPayload
  protocolVersion : int      must equal PANEL_PROTOCOL_VERSION
  menuId          : long     > 0, ties a result to the screen that asked
  revision        : long     > 0, bumps on page switches, not ordinary refreshes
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
| `Contracts` | balance, walletReady, canTake, canPublish, canCancel, open (8), taken (8), published (8): title, hint, target, progress, escrow, person, taken |
| `Tax` | arrears, autodebit, suspendedClaims, invoices (16): kind, label, amount, due, overdue |
| `Claims` | allowance, rows (8): dimension, four rectangle bounds, trusted count, arrears, suspended |
| `Profile` (not bookmarked) | name, nusaId, guild, balance, claimedBlocks, freeBlocks, payEnabled, payees (4): name, nusaId, guild, playerId |

A quest row's progress is capped at its target before it is encoded, so a stale row can never read 7/5 — the record
refuses to be constructed that way. The contract page splits the lists on the server for the same reason: the client
must not decide which row a button applies to. A contract the viewer published is never on their board, and a contract
that is both published and taken by the viewer cannot exist.

## Actions

`PanelAction` is the guild, tax, claim, profile and contract intent set: `GUILD_CREATE`, `GUILD_INVITE`,
`GUILD_ACCEPT`, `GUILD_LEAVE`, `GUILD_KICK`, `GUILD_TRANSFER`, `GUILD_RENAME`, `GUILD_DESCRIBE`, `GUILD_DISBAND`,
`TAX_PAY`, `TAX_AUTODEBIT_ON`, `TAX_AUTODEBIT_OFF`, `CLAIM_NEW`, `CLAIM_RELEASE`, `CLAIM_TRUST`, `CLAIM_UNTRUST`,
`PAY_SEND`, `QUEST_TAKE`, `QUEST_RELEASE`, `QUEST_CANCEL`, `QUEST_PUBLISH`.
Each action request carries `menuId`, `revision`, `requestId`, the action, and its target. `CLAIM_RELEASE` names exactly
`dimension|minX|minZ|maxX|maxZ`. The server checks the current book and page, then rechecks the exact claim bounds,
ownership, release permission, and arrears. It replies and refreshes the list after the durable delete. The retained
`PAY_SEND` wire target pins the payee's UUID; its operation ID is random, not derived from the book's request counter.
`QUEST_TAKE`, `QUEST_RELEASE` and `QUEST_CANCEL` name the contract's title. `QUEST_PUBLISH` names
`kind|target|escrow|subject|title`, and the server parses it, refuses an `admin` kind, and lets the repository check the
balance and write the escrow. A title matching more than one contract is refused rather than guessed, because a click
cannot be undone.

Results arrive on `nusacore:panel_action_result_v1`, separately from the claim result payload, so a guild action can
never consume the claim screen's pending request. The sentence is rendered from `PanelText`, which is Indonesian and
walks the `GuildResult.Status` and `TaxResult.Status` enums — a status nobody translated fails `PanelTextTest` rather
than reaching a player as a raw key.

Rules carried over from the claim screen:

- **No optimistic view.** The page shows the result only after the committed change arrives as a new snapshot.
- **Paid actions name the price first.** `GUILD_CREATE`, `GUILD_RENAME`, `GUILD_DESCRIBE` and `QUEST_PUBLISH` show the
  configured price (or, for a contract, the escrow and the balance before and after it) before the click; with creation
  not configured the create button is **absent**, not disabled.
- **Destructive actions ask once.** Release, disband and transfer take a second press. A release confirmation stays
  with the selected claim and is cancelled when the player changes pages.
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
notifies the panel runtime. A late close for an older book does not close the current one.

## What this slice does not do

- **No counts on the rail.** The approved design put a count beside each page (members, quests, unpaid invoices, the
  last one red when it is overdue). The frame has nowhere to get those numbers before a page has been opened: the
  payload describes one page at a time. The clean fix is a small `counts` block carried with every page snapshot, or a
  separate summary packet sent when the menu opens. Not built yet.
- **The balance is sent but not drawn.** `Guild.balance` is on the wire and `PanelText` has no reader for it; the
  header shows the page title only, where the design showed a Scrip chip.
- **Claim list capacity is unchanged.** The page keeps a visible card actionable when it expands, but the payload has
  eight rows and the book has no claim pager. Use `/unclaim` at a claim that does not fit; use `/untrust` to revoke access.
- No guild treasury, guild tree, GP spending, or referral state — those decisions are still open (GQ-016, GQ-020).
- No quest acceptance or cycle reset; the engine has no cycle yet (the column exists and is always 1).
- No admin quest editor in the panel. Quest definitions stay command-created (GQ-005).
- No contract expiry, shared contract, item reward, or publisher reputation. The Kontrak page shows what the commands
  already enforce; it adds no rule of its own.
- The shop is not a page. It stays behind the keeper's right click, by decision.

## Verification that is still required

`ClaimPanelClickTest` exercises the drawn release and trust buttons at their registered hitboxes, including a compact
window. `PanelClaimReleaseTest` drives the request through the panel handler and claim service, including duplicate
requests and a failed commit. `PanelContractsTest` drives publish, take, release and cancel through the panel handler
against the real SQLite quest repository, and checks the permission refusal. A real Fabric client published, listed and
cancelled a contract on the Kontrak page, with the ledger confirming the charge and refund. A two-player pass on a real
server is still needed — take by one player, release, and the publisher's view of the taker — together with the
LuckPerms checklist.
