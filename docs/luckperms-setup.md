# LuckPerms setup for NusaCore

This is a complete LuckPerms configuration for a NusaCore server: a five-group
hierarchy, automatic member permissions for first-time players, least-privilege
grants for active NusaCore permissions, and a separate plan for
permissions that do not exist yet.

It is written for a fresh LuckPerms install and can be applied from the server
console. Re-running the blocks is safe.

> **This page is the example scheme, not the live server's.** PROD-telcraft
> already runs its own hierarchy — `owner`, `admin`, `mod`, `helper`, `youtube`,
> `twitch`, `developer`, `builder`, `legend`, `hero`, `megavip`, `ultravip`,
> `vipplus`, `vip`, `default` — and its `owner` group holds the `*` wildcard. The
> grants actually applied there on 2026-11-24 are in
> `deploy/nusacore-0.2.3-server/permissions-luckperms.txt`. Do not run the
> `creategroup member/staff/...` block below on that server; it would add a
> second, parallel hierarchy.

Two things to know before you start:

- NusaCore never assigns a LuckPerms group on join. The automatic first-join
  behavior in this guide comes from LuckPerms itself.
- LuckPerms v5 has **no `/lp defaultgroup set` command**. The default group's
  name is fixed to `default`. Section 4 explains this and gives the supported
  equivalent, which is what the setup block uses.

## Menu, sidebar and wallet access

`nusacore.menu.open` opens `/menu`. `nusacore.hud.land` enables NusaHUD, and
`nusacore.currency.balance` additionally enables its Scrip row. The balance node
also allows `/scrip`; it does not allow grants or reveal another player's wallet.
Section 5 shows optional member grants. The old proposed `nusacore.menu` name is not used.

Guild nodes are separate: ten `nusacore.guild.*` nodes gate the `/guild` subcommands, and they gate the command rather
than the guild role. `nusacore.guild.kick` still only works for an owner. See [`guild-setup.md`](guild-setup.md) for the
settings file a guild server needs before creation is possible.

## 1. What NusaCore checks today

The active permission nodes are listed in
`src/main/java/com/dave/nusacore/core/permission/PermissionNodes.java`:

| Node | Gates | Notes |
|---|---|---|
| `nusacore.spawn.lobby` | `/lobby` | Re-checked during the 5-second countdown; losing it cancels the teleport. |
| `nusacore.spawn.setlobby` | `/setlobby` | Admin-only grant: move the vanilla Overworld world spawn to the executing player's block. A `/lobby` grant alone does not allow this. |
| `nusacore.claim.create` | `/claim`, `/claim info`, `/claim border`, and stick inspection | Denying this node also blocks the read-only claim tools. |
| `nusacore.claim.unclaim` | `/unclaim` | Owner-only in the command itself. |
| `nusacore.claim.trust` | `/trust` and `/untrust` | Owner-only in the command itself; trust scopes are not separate nodes. |
| `nusacore.claim.admin` | `/claim admin`, `/claim admin remove` | Creates and removes administrator claims. Does **not** bypass protection. |
| `nusacore.admin.bypass` | Claim protection checks | Skips protection. Does **not** grant claim management. |
| `nusacore.menu.open` | `/menu` | Opens the claim screen. Actions still require their own permissions. |
| `nusacore.hud.land` | NusaHUD sidebar | Enables the read-only sidebar but does not grant wallet access or claim management. |
| `nusacore.currency.balance` | `/scrip`, NusaHUD Scrip row | Reads only the player's own balance. The sidebar also needs `nusacore.hud.land`. |
| `nusacore.currency.admin.grant` | `/scrip grant <player> <amount>` | Creates Scrip for an online target. Grant separately to a trusted operator if needed. |
| `nusacore.currency.pay` | `/pay <player> <amount>` | Sends Scrip already in the wallet to an online player. Cannot create or destroy Scrip. |
| `nusacore.playtime.view` | `/playtime` | Reads the caller's own vanilla `play_time` counter. Nothing is stored by NusaCore. |
| `nusacore.playtime.others` | `/playtime <player>` | Reads another **online** player's counter. Separate from the self node so own hours can be public without exposing everyone's. |
| `nusacore.economy.stats` | `/economy stats [days]`, `/economy progress [days]` | Staff-only read-only reports: wallet distribution and faucet/sink, plus Scrip per played hour from daily snapshots. |
| `nusacore.profile.view` | Reserved profile panel | The restored 0.4.1 book has no Profil bookmark; `/nusaid` uses `nusacore.identity.view`. |
| `nusacore.guild.create` | `/guild create <name>` | Charges the founder the configured price. Refused without a price and cap in `config/nusacore-guild.json`. |
| `nusacore.guild.info` | `/guild`, `/guild info [name]` | Read-only. |
| `nusacore.guild.list` | `/guild list` | Read-only. |
| `nusacore.guild.invite` | `/guild invite <player>` | Any member may invite; the role is checked by the rules, not the node. |
| `nusacore.guild.accept` | `/guild accept`, `/guild decline`, `/guild invites` | Only for a player holding a pending invite. |
| `nusacore.guild.leave` | `/guild leave` | Refused for an owner regardless of the node. |
| `nusacore.guild.kick` | `/guild kick <player>` | Owner only, checked by the rules. |
| `nusacore.guild.transfer` | `/guild transfer <player> confirm` | Owner only, checked by the rules. |
| `nusacore.guild.manage` | `/guild rename`, `/guild describe` | Owner only. Charges the configured price. |
| `nusacore.guild.disband` | `/guild disband confirm` | Owner only. Refunds the configured share of the recorded price. |
| `nusacore.quest.list` | `/quest`, `/quest list` | Read-only. Lists the definitions. |
| `nusacore.quest.info` | `/quest info`, `/quest points` | Read-only. Your progress and PP/GP. |
| `nusacore.quest.admin` | `/quest create`, `/quest delete`, `/quest grant` | Administrator only. Grants progress by hand. |
| `nusacore.tax.view` | `/tax`, `/tax list` | Read-only. Your invoices and what you owe. |
| `nusacore.tax.pay` | `/tax pay`, `/tax autodebit` | Your own invoices only. The payer is checked by the rules. |
| `nusacore.tax.admin` | `/tax issue` | Administrator only. Issues everything that has come due. |
| `nusacore.shop.sell` | Right-click Penjual, `/shop`, `/shop prices` | Allows selling, not editing prices. |
| `nusacore.shop.admin` | `/shop npc spawn`, `/shop npc remove` | Allows placing and removing keepers, not editing prices. |
| `nusacore.shop.catalog` | `/shop admin` (0.4.2 dev) | Edits prices for all keepers. Grant only to staff who manage the economy; do not grant to the default group. |
| `nusacore.revival.exempt` | Revive a horse without paying the fee | Staff only. The fee applies to everyone else. |
| `nusacore.horse.exempt` | Own horses past the configured cap | Staff only. The cap applies to everyone else. |

Behavior that affects how you grant them:

- Every check falls back to **denied** when no permission provider answers.
- **Operator status is not a bypass.** NusaCore checks the node, not the vanilla
  permission level. `/op` does not add LuckPerms nodes.
- **Console is not a player.** `/setlobby`, `/claim`, `/claim info`, and `/menu` refuse
  non-player sources even if the console has the node.
- NusaCore does not expand wildcards itself. LuckPerms resolves a held
  `nusacore.*` or `nusacore.claim.*` grant when it answers the check, so a
  wildcard grant is effective and dangerous. Section 12 lists the grants to
  avoid.

## 2. Before you start

1. Install the **LuckPerms Fabric build** on the server. NusaCore reaches it
   through the Fabric Permissions API; it is an optional runtime provider.
2. Confirm `/lp info` works and that you can run `/lp` commands. Keep console
   access or a second owner account so a bad group edit cannot lock you out.
3. Back up before changing anything:
   - `/lp export before-nusacore.json` writes an export relative to the
     LuckPerms data directory.
   - For a full backup, stop the server and copy the LuckPerms data directory
     (on Fabric, normally `mods/luckperms/`, with configuration in
     `config/luckperms/`).
4. Decide which account is the owner. Only that account should hold
   `nusacore.admin.bypass`.

## 3. Group model

| Group | Inherits from | NusaCore nodes | Purpose |
|---|---|---|---|
| `default` | `member` | none | The fixed group LuckPerms gives a user with no group. It exists only to pull in `member`. |
| `member` | — | `spawn.lobby`, `claim.create`, `claim.unclaim`, `claim.trust` | Normal player. |
| `staff` | `member` | none | Probation/helper step. Adds nothing dangerous; future moderation nodes attach here. |
| `moderator` | `staff` | `claim.admin` | Creates and removes administrator claims for spawn and event areas. |
| `admin` | `moderator` | `admin.bypass` | Skips claim protection. The only group that does. |

Effective NusaCore permissions:

| Player is in | Gets |
|---|---|
| `default` (everyone) | the four `member` nodes, through inheritance |
| `staff` | the four `member` nodes |
| `moderator` | the four `member` nodes plus `nusacore.claim.admin` |
| `admin` | the moderator's grants plus `nusacore.admin.bypass` |

Optional member grants are inherited by the other groups. Scrip grant permission
and permission to move the lobby are not included in the base hierarchy. Give a
designated admin `nusacore.spawn.setlobby` explicitly, for example
`lp user <admin> permission set nusacore.spawn.setlobby true`.

Design reasons:

- **`default` has no direct grants.** All player permissions live on `member`,
  so there is one place to change them. `default` exists because LuckPerms
  always gives it to users; it inherits `member` so those users get the player
  nodes.
- **`staff` has no NusaCore node on purpose.** A new helper cannot create
  administrator claims or bypass protection by accident. Attach future
  moderation nodes (for example block-log inspection) to `staff` when those
  features exist. If you do not want a probation step, delete `staff` and make
  `moderator` inherit `member` directly; nothing else changes.
- **`claim.admin` sits on `moderator`, not `admin`.** Creating an administrator
  claim is a moderation action: it locks an area for the server. The creator
  still cannot build inside that claim without `nusacore.admin.bypass`, because
  administrator claims have no player owner.
- **`bypass` sits on `admin` only.** It is the most powerful NusaCore node.
  Section 12 explains how to make it rarer than the group if you need to.

## 4. First join: what actually assigns `member`

### The short version

LuckPerms gives the fixed group `default` to a user who has no group. Making
`default` inherit `member` means every such user resolves to
`default` → `member`, so `member`'s four nodes apply from their first check.

That is the whole mechanism. NusaCore is not involved.

### Why not `/lp defaultgroup set member`?

`/lp defaultgroup set` is **not a LuckPerms v5 command**. The default group name
is a constant, `GroupManager.DEFAULT_GROUP_NAME = "default"`, and LuckPerms's own
Default Groups page explains that the name is deliberately not configurable: a
configurable default would leave existing users behind in the old group when it
changes. Running `/lp defaultgroup set member` produces an unknown-command error.

The supported equivalent, and the one this guide uses, is:

```
lp group default parent add member
```

That makes the fixed entry group inherit the player group. If you have seen
`/lp defaultgroup set member` in another guide, it belongs to a different
permissions plugin or a custom fork. Do not build a setup around it.

### What "placement" means here

- It is **inheritance**, evaluated at check time, not a copy. Editing `member`
  later changes permissions for everyone who inherits it, including players who
  joined before the edit.
- It is **not a one-time event**. LuckPerms gives a user the `default` parent
  (`giveDefaultIfNeeded`), and a user who has a stored primary group but no
  groups at all is repaired back to `default`. The permission check then walks
  `default` → `member` every time it runs.
- A user's **primary group** will usually show as `default` in
  `/lp user <name> info`, because that is the group LuckPerms stores. `member`
  is inherited. For permissions this is equivalent. If you want a different
  label in LuckPerms output, set a display name on `default`:
  `lp group default setdisplayname Player`.
  Do not use `Member` as the display name: a real `member` group exists, and
  name lookups resolve to it first.
- If you need the stored primary group to literally be `member`, either run
  `lp user <name> parent set member` by hand for that player, or use a join-time
  command from another plugin. NusaCore does not provide one.

### Existing players

Because LuckPerms already gave existing users the `default` parent, the
inheritance line applies to them too. No per-user migration is needed for a
normal player who still has `default`.

Check the exceptions:

```
lp user <name> parent info
lp user <name> permission check nusacore.claim.create
```

A player misses `member` only if `default` was deliberately removed from them,
or if they were moved to a custom group that does not inherit `member`. Fix the
group chain rather than granting nodes to the user:

```
lp user <name> parent add member
lp group <custom-group> parent add member
```

Use `parent add`, not `parent set`, on a staff member: `parent set` clears all
of their existing parents.

If you previously followed the shorter block in `README.md`, the four player
nodes may be granted directly to `default`. That still works, and it is
redundant with `member`. To leave one source of truth, verify `member` first,
then unset the duplicates:

```
lp group default permission unset nusacore.spawn.lobby
lp group default permission unset nusacore.claim.create
lp group default permission unset nusacore.claim.unclaim
lp group default permission unset nusacore.claim.trust
```

Do not clear all of `default`'s permissions: another plugin may have granted
nodes there that have nothing to do with NusaCore.

### A newcomer or trial group

LuckPerms supports temporary membership natively:

```
lp creategroup newcomer
lp group newcomer parent add member
lp group newcomer setweight 150
lp group newcomer permission set nusacore.claim.create false
lp user <name> parent addtemp newcomer 7d
```

`parent addtemp` expires on its own; `parent removetemp newcomer` ends it early.
The weight (150) is above `member` (100) so the deny wins while the trial
lasts, and below `staff` (200) so it cannot interfere with staff grants.

Simpler alternative without a group, using a user-level deny that always
overrides inherited grants:

```
lp user <name> permission settemp nusacore.claim.create false 7d
```

Both are **manual**. Automatic assignment on first join requires a separate
mod or plugin that runs the command on join; NusaCore does not listen for joins
and will not do it. Denying `nusacore.claim.create` also blocks `/claim info`,
`/claim border` and stick inspection.

## 5. Copy-paste setup

Run from the server console, or in-game as a LuckPerms admin. Replace nothing in
this block; it uses active nodes only.

```
# 1. Create the groups. `default` already exists on a normal install and
#    cannot be renamed or deleted.
lp creategroup member
lp creategroup staff
lp creategroup moderator
lp creategroup admin

# 2. Inheritance. Read each line as "the left group inherits the right group".
#    `default` is the group LuckPerms gives every user, so this is what puts
#    first-time players on member's permissions.
lp group default parent add member
lp group staff parent add member
lp group moderator parent add staff
lp group admin parent add moderator

# Do NOT add `lp group member parent add default`. That creates a loop:
# default -> member -> default.

# 3. Weights. Higher weight wins when two inherited groups disagree on the
#    same node. They also make /lp user info and the web editor readable.
lp group default setweight 0
lp group member setweight 100
lp group staff setweight 200
lp group moderator setweight 300
lp group admin setweight 400

# 4. Base NusaCore permissions.
#    member: the four player-facing commands.
lp group member permission set nusacore.spawn.lobby true
lp group member permission set nusacore.claim.create true
lp group member permission set nusacore.claim.unclaim true
lp group member permission set nusacore.claim.trust true

#    moderator: create and remove administrator claims.
#    This does NOT bypass claim protection.
lp group moderator permission set nusacore.claim.admin true

#    admin: skip claim protection. This is the only bypass grant.
#    It does NOT grant /claim admin.
lp group admin permission set nusacore.admin.bypass true

#    staff deliberately has no extra NusaCore node. It is the probation step
#    between member and moderator.

# 5. Optional: open the claim screen. Actions remain individually gated.
lp group member permission set nusacore.menu.open true

# 6. Optional: show NusaHUD, and let players read their own Scrip balance.
#    Omit the balance grant to show land only; /scrip also requires that grant.
lp group member permission set nusacore.hud.land true
lp group member permission set nusacore.currency.balance true

# 6b. Optional: player-to-player Scrip through /pay.
lp group member permission set nusacore.currency.pay true

# 7. Optional: guilds. The nodes gate the command, not the role, so an owner is
#    still the only player a kick, transfer, rename, or disband applies to.
#    Creation also needs config/nusacore-guild.json; see docs/guild-setup.md.
lp group member permission set nusacore.guild.create true
lp group member permission set nusacore.guild.info true
lp group member permission set nusacore.guild.list true
lp group member permission set nusacore.guild.invite true
lp group member permission set nusacore.guild.accept true
lp group member permission set nusacore.guild.leave true
lp group member permission set nusacore.guild.manage true
lp group member permission set nusacore.guild.kick true
lp group member permission set nusacore.guild.transfer true
lp group member permission set nusacore.guild.disband true

# Quests: everyone may read the list and their own progress. Defining, deleting,
# and granting is administrator work and belongs on the staff group only.
lp group member permission set nusacore.quest.list true
lp group member permission set nusacore.quest.info true

# Tax: everyone may see and pay their own invoices. Issuing on demand is
# administrator work.
lp group member permission set nusacore.tax.view true
lp group member permission set nusacore.tax.pay true

# The revival fee has no member grant: it applies to everyone by default, and only
# staff need the exemption node. The horse cap works the same way.
```

`default` may not exist yet on a brand-new install. If
`lp group default parent add member` reports that the group does not exist, run
`lp creategroup default` once and repeat that line.

## 6. Verification

### Group and node checks

```
lp group default parent info
lp group staff parent info
lp group moderator parent info
lp group admin parent info

lp group member permission info
lp group moderator permission info
lp group admin permission info

lp group default permission info
```

Expected:

- `default` lists `member` as a parent.
- `staff` lists `member`; `moderator` lists `staff`; `admin` lists `moderator`.
- `member` lists exactly the four player nodes.
- `moderator` lists `nusacore.claim.admin`.
- `admin` lists `nusacore.admin.bypass`.
- `default` lists no NusaCore nodes of its own.

### User checks

```
lp user <name> info
lp user <name> parent info
lp user <name> permission check nusacore.claim.create
lp user <name> permission check nusacore.claim.admin
lp user <name> permission check nusacore.admin.bypass
```

Expected for a normal player: parents include `default`, and `claim.create` is
true from `member`; `claim.admin` and `admin.bypass` are false. For a moderator,
`claim.admin` is true and `admin.bypass` is false. For an admin, all three are
true.

### Live checks in game

Run these on a test server with two accounts (A = normal member, B = second
player), then an admin account.

1. A runs `/lobby`: the 5-second countdown starts and A is teleported to the
   Overworld world spawn.
2. A runs `/claim` in an unclaimed chunk: success. A moves to another chunk and
   runs `/claim`: refused because one free claim is already owned.
3. A runs `/claim info`: reports the owned chunk.
4. A runs `/trust B`, then B can break and place inside A's claim. A runs
   `/untrust B` and B can no longer do so.
5. A runs `/unclaim`: success, and `/claim` works again afterwards.
6. A runs `/claim admin`: refused with the NusaCore no-permission message.
7. The moderator runs `/claim admin`: success. The moderator still cannot break
   a block inside A's player claim.
8. Create a bypass-only test account: `lp user <name> parent add member`, then
   `lp user <name> permission set nusacore.admin.bypass true`. It can break a
   block inside A's player claim, but `/claim admin` is still refused. That is
   the separation in practice: bypass is not claim management.
9. Remove `nusacore.admin.bypass` from the admin account temporarily
   (`lp user <admin> permission set nusacore.admin.bypass false`) and confirm
   the same block break is refused; then restore it with
   `lp user <admin> permission unset nusacore.admin.bypass`.

If a check fails, turn on LuckPerms verbose output, run the command, and turn it
off:

```
lp verbose on
lp verbose off
```

Verbose output shows the node, the result, and the group or user that supplied
it.

### Safe order on an existing server

1. Export first: `/lp export before-nusacore.json`.
2. Create the groups and inheritance from section 5.
3. Grant the nodes to `member`, `moderator`, and `admin`.
4. Verify with an alt account before touching `default`'s old grants.
5. Unset the four duplicate player nodes from `default`, if they were there.
6. Only then remove or rename old custom groups.

## 7. Assigning and removing users

Replace `<name>` with a real username or a UUID.

```
# Add a group without removing existing groups
lp user <name> parent add staff

# Replace all of a user's groups with one group
# (this clears existing parents, so use it deliberately)
lp user <name> parent set member

# Remove one group
lp user <name> parent remove staff

# Inspect
lp user <name> parent info
lp user <name> info
```

Examples:

```
lp user Alex parent add staff
lp user Alex parent remove staff
lp user Alex parent set member
lp user Alex permission check nusacore.claim.admin
```

A promoted user keeps `default` unless it was removed, so they keep the
`member` permissions through `default` even after `parent add staff`. If you use
`parent set staff`, `staff` inherits `member`, so the player permissions remain.

## 8. Promotion tracks

Tracks are ordered group lists used by `/lp user ... promote` and `demote`. They
are **separate from the default group**: a track changes a user's parents; it
does not change which group LuckPerms gives new users.

```
lp createtrack nusacore-staff
lp track nusacore-staff append staff
lp track nusacore-staff append moderator

lp user <name> promote nusacore-staff
lp user <name> demote nusacore-staff
```

The first `promote` adds `staff` (the first group on the track). The second
replaces it with `moderator`. `demote` reverses that. `admin` is deliberately
not on the track: promote to `moderator`, then add `admin` by hand
(`lp user <name> parent add admin`) so the bypass node is never one typo away
from a helper.

`/lp user <name> showtracks` shows the tracks a user is on. Use
`lp track nusacore-staff info` to review the order.

## 9. Deny overrides and weights

An explicit `false` beats an inherited `true`:

```
# Stop one player from claiming without touching the group
lp user <name> permission set nusacore.claim.create false

# Stop a whole group (affects everyone who inherits it)
lp group member permission set nusacore.claim.create false
```

Remember that `nusacore.claim.create` also blocks `/claim info`.

Weights decide conflicts between two inherited groups that grant the same node
differently. Higher weight wins. The setup uses:

| Group | Weight |
|---|---|
| `default` | 0 |
| `member` | 100 |
| `staff` | 200 |
| `moderator` | 300 |
| `admin` | 400 |

The gaps leave room to insert a rank later without renumbering. LuckPerms also
accepts negative weights; keep the order rather than the exact numbers.

Prefer a user-level deny when you only need to exclude one person. Prefer
weights when two groups legitimately disagree for a whole population (for
example, a trial group that denies claiming). After any weight or deny change,
re-check with `lp user <name> permission check <node>`; do not assume the
result.

## 10. Offline players, UUIDs, and name changes

- LuckPerms stores users by UUID. `/lp user <name> ...` resolves a username it
  already knows, including an offline player, from its own data.
- A name the server has never seen cannot be resolved without a lookup, so
  assigning by name may fail. Use the UUID instead:
  `lp user 069a79f4-44e9-4726-a5be-fca90e38aaf5 parent add member`.
- Grants follow the UUID, not the name. After a username change, the old grants
  still apply; use the new name or the UUID to inspect them.
- NusaCore's own `/trust` and `/untrust` also accept a name or a UUID. A name is
  resolved from the online player list or the server's profile cache, so trust
  changes for an offline player work only when that profile is already known.
  That is separate from LuckPerms group assignment.

## 11. Backups, reload, and sync

- Permission edits apply immediately. There is no need to restart the server or
  run a reload after `lp group ... permission set`.
- `/lp reloadconfig` reloads `config.yml` only. It does not reload permission
  data, and it is not needed for anything in this guide.
- `/lp sync` forces a refresh from the storage backend. Use it after restoring a
  backup or editing data outside the running server.
- On a network with a messaging service configured, `/lp networksync` pushes
  changes to the other servers. Without a messaging service, run `/lp sync` on
  each server or restart them.
- Backups: `/lp export <file>` for a portable export, plus a copy of the
  LuckPerms data directory or database while the server is stopped. Keep the
  export from before your first change until the setup is verified.
- `/lp editor` opens the web editor for bulk review. Treat the link as
  sensitive; it grants edit access to the permission data.

## 12. Grants to avoid

Never run these:

```
# Includes nusacore.admin.bypass, which skips all claim protection
lp group member permission set nusacore.* true

# Includes nusacore.claim.admin
lp group member permission set nusacore.claim.* true

# Everything, including LuckPerms administration
lp group member permission set * true
```

Reasons:

- `nusacore.*` matches `nusacore.admin.bypass`. One wildcard gives every holder
  the ability to build and open containers inside every claim.
- `nusacore.claim.*` matches `nusacore.claim.admin`, so it lets the holder
  create administrator claims on any chunk.
- `*` and `luckperms.*` also hand over permission administration, which is a
  larger problem than NusaCore.

`nusacore.admin.bypass` is powerful but narrow: it skips protection checks and
does nothing else. If you want it to be rarer than the `admin` group:

```
# Remove it from the group
lp group admin permission unset nusacore.admin.bypass

# Grant it to one account for one day
lp user <name> permission settemp nusacore.admin.bypass true 1d
```

`nusacore.claim.admin` is separate and is not implied by bypass. An account with
only bypass cannot run `/claim admin`; an account with only `claim.admin` can
manage administrator claims but is still subject to protection inside them.

## 13. Future permissions (NOT ACTIVE)

**Every node in this table is a proposal. None of them exist in
`PermissionNodes.java` today, none are checked by any code, and none may be
granted yet.** They are listed so the group model has somewhere to grow, not as
a configuration to apply.

| Proposed node | Future feature | Likely holder | Status |
|---|---|---|---|
| `nusacore.claim.transfer` | Transfer claim ownership | `member` (owner-only action) | Proposed; not implemented |
| `nusacore.claim.boundary` | Show claim borders | `member` | Proposed; may be client-side and need no node |
| `nusacore.claim.lifecycle` | Inspect, extend, or expire claims | `moderator` | Proposed; expiry policy is undecided |
| `nusacore.claim.limit.<count>` | Per-role claim allowance | `staff` and above | Proposed pattern, not a literal node; permission-vs-config shape is undecided |
| `nusacore.currency.admin` | Set, give, take balances | `admin` | Proposed; not implemented |
| `nusacore.guild.claim` | Guild-owned claim | Guild leader | Proposed; not implemented |
| `nusacore.guild.admin` | Manage any guild | `admin` | Proposed; not implemented |
| `nusacore.log.inspect` | Inspect block logs | `moderator` | Proposed; block logging is later work |
| `nusacore.log.rollback` | Roll back block changes | `admin` | Proposed; block logging is later work |

`nusacore.quest.list`, `.info`, and `.admin` were listed here as proposals in an earlier revision and are now
implemented; they are in the active table in section 1.

`nusacore.currency.pay` is implemented and is in the setup block in section 5. `nusacore.profile.view` remains reserved
while the Profil bookmark is not shown.

`nusacore.guild.create`, `.info`, `.list`, `.invite`, `.accept`, `.leave`, `.manage`, `.kick`, `.transfer`, and
`.disband` were listed here as proposals in an earlier revision and are now implemented; they are in the active table in
section 1 and the setup block in section 5.

Rules for this table:

1. **Do not grant any of these now.** LuckPerms will store an unknown node
   without an error, so a pre-grant looks successful while doing nothing.
2. A pre-grant is also a future risk: if a later build implements the same node
   name with broader behavior, the grant becomes live without review.
3. Node names are placeholders. The feature may ship with a different name or
   split into several nodes. Do not treat this table as an API contract.
4. Some future behavior should not be a LuckPerms node at all. Protocol version
   and handshake policy, client rendering, and GUI capability are server-side
   policy or client features. Every GUI action must remain available as a
   command, and those command nodes are the real permission gate.
5. Guild-internal roles (leader, officer, member) belong to the guild module,
   not to LuckPerms. Do not model them as server groups unless you want every
   guild rank to be a server-wide rank.

## 14. Adding a future node safely

When a feature is actually implemented, add its node before granting it:

1. Add a constant to
   `src/main/java/com/dave/nusacore/core/permission/PermissionNodes.java` with a
   javadoc line naming the command it gates.
2. Check it on the server at the command or service boundary. A node that is
   never checked does nothing.
3. Add a test that covers both the allowed and denied paths, following the
   existing permission tests.
4. Move the row from the proposed table to the active table in this document
   and update the README's command table.
5. Grant it to the intended group, then verify with
   `lp user <name> permission check <node>` and an in-game action.
6. If the node is dangerous (bypass, rollback, guild administration), grant it
   to a smaller group or per user, not to `member`.

## 15. Troubleshooting

| Symptom | What to check |
|---|---|
| A member gets "no permission" | `lp user <name> permission check <node>`; `lp user <name> parent info`; look for a user-level `false`; `lp verbose on`. |
| A new player has no commands | `lp group default parent info` must list `member`; `lp user <name> parent info` must list `default`; `/lp info` must show working storage. |
| `/lp defaultgroup` is unknown | Expected. LuckPerms v5 has no such command; use `lp group default parent add member`. See section 4. |
| A moderator cannot use `/claim admin` | `lp group moderator permission info`; remember bypass does not grant claim management. |
| An admin cannot build in an administrator claim | Expected unless they hold `nusacore.admin.bypass`; claim administration does not grant building. Grant bypass or use an account that has it. |
| A promoted staff member lost player permissions | They were moved with `parent set` to a group that does not inherit `member`; run `lp group <group> parent add member` or add `member` to the user. |
| A grant "worked" but nothing happens | It is probably a proposed or misspelled node. Check `PermissionNodes.java`; LuckPerms stores unknown nodes silently. |
| Changes are missing on another server | `/lp networksync` with a messaging service, or `/lp sync` on that server; confirm both servers share the same storage. |
| A wildcard was granted by accident | `lp group <group> permission info`; unset the wildcard; re-check `nusacore.admin.bypass` for every affected group. |
| A player can build in every claim | Check `lp user <name> permission check nusacore.admin.bypass` and remove the group or user grant that supplies it. |

## 16. Sources and verification status

Repository facts:

- Active nodes and their gates were read from
  `src/main/java/com/dave/nusacore/core/permission/PermissionNodes.java`,
  `ClaimCommands.java`, `ClaimMenuRuntime.java`, `ClaimStorageLifecycle.java`,
  `LobbyCountdownRuntime.java`, `ClaimHudRuntime.java`, and `ScripCommands.java`.
- Command behavior, default-deny, the wildcard warning, and the separation of
  `claim.admin` from `admin.bypass` follow `README.md`.
- Future modules and their intended scope follow `../context.md` (currency,
  guild, quest, GUI, transfer, boundaries, expiry, block logging).

LuckPerms facts:

- The default group name is fixed: `GroupManager.DEFAULT_GROUP_NAME = "default"`.
- A user with no group is given `default` as a parent
  (`AbstractUserManager.giveDefaultIfNeeded`), which is why `default` inheriting
  `member` covers first-time and existing players.
- The Default Groups page recommends making `default` inherit another group
  rather than expecting the default group to be configurable.
- Command syntax follows the LuckPerms command pages for Group, Parent,
  Permission, Track, and General commands (`creategroup`, `parent add|set|remove`,
  `permission set|unset|settemp|check`, `createtrack`, `track append`,
  `promote|demote`, `setweight`, `export`, `sync`, `networksync`,
  `reloadconfig`).

Not verified:

- No command in this guide has been run against a live LuckPerms install, and
  no live NusaCore permission check was observed. The repository's own README
  manual checklist and section 6 above are the live verification steps.
- The exact LuckPerms build for Minecraft 1.21.1 may differ in cosmetic output.
  If a command is rejected, check `/lp` tab completion before assuming the
  syntax here is wrong; the command names above are the stable ones.

