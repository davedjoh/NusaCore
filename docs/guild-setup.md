# Guild setup

NusaCore guilds are off until the server owner decides the numbers. The guild/quest decision log leaves the creation
price, the rename and description prices, the disband refund share, and the member cap open, and an open parameter
must not be filled in silently. So there is no default: the settings come from one file, and a command that needs a
missing setting refuses with a message naming it.

## 1. The settings file

Create `config/nusacore-guild.json` in the server directory:

```json
{
  "creationPrice": 2500,
  "renamePrice": 500,
  "descriptionPrice": 250,
  "disbandRefundPercent": 50,
  "memberCap": 20
}
```

These are the values this server agreed to in GQ-075. They are not defaults: a server without the file refuses
`/guild create` and names the missing key, and a server may use any other numbers.

| Key | Meaning | Decision |
|---|---|---|
| `creationPrice` | Scrip charged once to the founder. Recorded on the guild and used as the refund base. | GQ-025, GQ-017 |
| `renamePrice` | Scrip charged to change the guild name. | GQ-013 |
| `descriptionPrice` | Scrip charged to change the guild description. | GQ-013 |
| `disbandRefundPercent` | Share of the recorded creation price returned on disband, 0-99. | GQ-014 |
| `memberCap` | One fixed member limit shared by every guild, 2-512. | GQ-024 |

`creationPrice` and `memberCap` are the minimum: without both, `/guild create` refuses and the server logs that guild
creation is disabled. The other three gate only their own command, so a server can start with paid creation and free
renaming.

Every value must be a whole number. An out-of-range or non-numeric value disables the whole feature rather than being
clamped, and the reason is logged at startup.

## 2. Permissions

Nothing is granted by default, including for operators. Grant the nodes a group actually needs:

```text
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
```

The nodes gate the command, not the role. `nusacore.guild.kick` still only works for an owner, and
`nusacore.guild.leave` still refuses an owner. That is deliberate: a permission decides whether a player may use a
command at all, while ownership decides whether the command applies to them.

## 3. Commands

| Command | Who | Cost |
|---|---|---|
| `/guild` or `/guild info` | any member | free |
| `/guild info <name>` | anyone with the node | free |
| `/guild list` | anyone with the node | free |
| `/guild invites` | anyone with the node | free |
| `/guild create <name>` | a player with no guild | `creationPrice` |
| `/guild invite <player>` | any member | free |
| `/guild accept <name>` | an invited player | free |
| `/guild decline <name>` | an invited player | free |
| `/guild leave` | a member who is not the owner | free |
| `/guild kick <player>` | owner | free |
| `/guild transfer <player> confirm` | owner | free |
| `/guild rename <name>` | owner | `renamePrice` |
| `/guild describe <text>` | owner | `descriptionPrice` |
| `/guild disband confirm` | owner | returns `disbandRefundPercent` |

The same actions exist in the book: `/menu` → Guild → **Undang** opens the invite form, where **Pilih pemain** offers
the server's player list (online first, then recently seen) so an invite does not depend on spelling a name correctly.
Clicking a name fills the field; the form still sends the request, and the guild service resolves it like the command.

Names are 3-24 letters, digits, or underscores and are unique regardless of case. Descriptions are up to 120
characters on one line.

## 4. What a guild costs and returns

Creation debits the founder's own Scrip wallet, not a guild treasury: there is no guild wallet in this version
(GQ-017). The amount charged is stored on the guild row together with the currency operation that paid it, so a later
change to `creationPrice` cannot inflate a refund (GQ-025).

Disband returns `disbandRefundPercent` of that recorded price, rounded down, to the player who is the owner at the time
of the disband. The receiver is not fixed by the decision log; paying the current owner is the implemented rule.

## 5. Storage

Guilds live in the economy database, `world/data/nusacore-currency.db`, next to the Scrip wallet and the ledger. That
is not an accident: a paid guild action debits the wallet, writes one ledger row, and changes the guild rows in a
single SQLite transaction, so a purchase can never take Scrip without leaving a guild and a guild can never exist
without its purchase in the ledger.

The guild schema records its own version in a `nusacore_schema` table, so it can grow without touching the wallet
schema's `PRAGMA user_version`.

## 6. Not implemented in this slice

These are open or deferred in the decision log and have no code:

- referral rewards and qualification (needs guild-quest contribution, GQ-020)
- officer role (GQ-019), guild tree (GQ-016, GQ-040), GP and quests
- guild tax and invoices (GQ-042 onward)
- a guild wallet or treasury (GQ-017)
- cooldown and rejoin rules for changing guild (GQ-018, open)
- admin guild commands
