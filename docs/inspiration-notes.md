# Inspiration notes: ideas from other claim, economy and quest mods

Written 2026-11-21. Purpose: ideas and gaps only. NusaCore does not copy code from these projects. Each feature is written from our own spec and decision log.

## Licenses (decide what may be reused)

| Project | License | Source |
|---|---|---|
| Claim-System (Notch99) | MIT | GitHub repo metadata |
| Impactor (NickImpact) | MIT | GitHub repo metadata |
| Open Parties and Claims | LGPL-3.0-only | `LICENSE` file |
| FTB Chunks | All Rights Reserved, source visible | `LICENSE.md`, README |
| Flan | ARR | `fabric.mod.json` (`"license": "ARR"`) |

Treat the ARR projects as read-the-docs only. Nothing here was verified for FTB Quests, FTB Teams or SimpleQuests licenses.

## Ideas worth considering

### Claims (from Flan docs, Claim-System)
- **Subclaims.** A claim inside a claim with its own permission set that can fall back to the parent. Possible later fit for guild-shared land. Source: https://wiki.blazing-coop.net/flan/user_guides/Getting-Started
- **Admin claims use no allowance.** Same as our decision. Flan also lets admin claims carry potion effects for players inside. Source: https://wiki.blazing-coop.net/flan/server/Admin%20Claims
- **Inspect tool.** Using an item (a stick by default) to check whether a block is claimed. Our `/claim info` covers the command side only.
- **Boundary rendering.** Claim-System draws edges and corner pillars with server-sent dust particles, per player, only while a tool is held. Already listed as unbuilt in our README.
- **Damage prevention and ignore lists.** Flan 1.12.9 changelog: per-claim damage-type prevention and a bypass list. Source: Flan `Changelog.md`.
- **Public API for other mods.** Flan exposes `ClaimHandler#canInteract(player, pos, permission)`. Our equivalent would be a small `ClaimService` interface.

### Economy (from Impactor README)
- Multiple currency types behind one service interface.
- `/baltop` leaderboard.
- Replaceable economy service so another mod can plug in.
- Impactor's default branch is `1.21.1`. The README still lists only 1.20.1 as supported, so its real 1.21.1 state is not verified.

### Quests (from SimpleQuests docs)
- Quests are defined in datapack JSON, server-side only, so clients need no mod. The mod ships no quests by itself.
- A web datapack generator exists for authoring them.
- Relevance: our admin-created quests could be data-driven instead of hardcoded. Not decided.

## Gaps this suggests for NusaCore

1. Boundary rendering (small, self-contained).
2. Inspect tool for claim checks without a command.
3. Public service interfaces (`ClaimService`, `CurrencyService`) documented for future modules.
4. `/baltop` leaderboard once transfers exist.
5. Decide whether quests are code or data before building them.

## Not worth copying

- Claim-System stores claims in a JSON file and scans every claim per check, and decides containers by block-name text. Our SQLite store, in-memory index and container classification are stronger.
- Claim-System's web panel ships with a default password of `admin`.

## Not verified

- Open Parties and Claims and FTB Chunks internals, FTB Quests and FTB Teams docs, Impactor's actual 1.21.1 support.
