# Quest setup

A quest is administrator-authored data (GQ-005). There are two ways to author one: `/quest create` at runtime, and
`config/nusacore-quests.json` for the quests a server ships with. Both end in the same table and obey the same rules.

## Why a file at all

`/quest create` is the right tool for an event or a test, but a new world has no quests and a player who logs in sees an
empty list. The file exists so a server starts with content instead of an empty `/quest list`, without a rebuild and
without someone typing seven commands after every reset.

## The file

`config/nusacore-quests.json`, read once at server start, after quest storage has loaded:

```json
{
  "quests": [
    {
      "key": "starter-stone",
      "scope": "personal",
      "title": "Starter: Stone Breaker",
      "objective": { "kind": "block_break", "subject": "minecraft:stone" },
      "target": 32,
      "reward": { "points": 10, "scrip": 50 }
    }
  ]
}
```

| Key | Required | Meaning |
|---|---|---|
| `key` | yes | stable identity, 1-64 lower-case letters, digits, `_`, `-` |
| `scope` | yes | `personal` or `guild` |
| `title` | yes | 3-48 characters, one line, what the player reads |
| `objective.kind` | yes | `block_break`, `block_place`, `entity_kill`, `entity_breed`, `item_craft`, `item_pickup`, `item_consume`, or `admin` |
| `objective.subject` | no | a namespaced id to match, empty or absent for any |
| `target` | yes | how much completes it, 1 to 1,000,000 |
| `reward.points` | no | PP for a personal quest, GP for a guild quest |
| `reward.scrip` | no | Scrip for a personal quest, the total bonus to split for a guild quest |
| `reward.items` | no | `[{"item": "minecraft:bread", "count": 3}]` |
| `reward.shareItems` | no | `true` splits the item counts among contributors instead of giving each the full entry |
| `minContribution` | no | per-quest eligibility threshold (GQ-033), 0 for none |
| `active` | no | `false` stores the quest without offering it or counting it |
| `daily` | no | `true` makes the quest count in the UTC day, so its progress resets at 00.00 UTC |

`reward.items` entries are also `[{"item": "...", "count": 3}]`. `_comment` and any other unknown key is ignored, so a
note in the file is safe.

## The rules the loader keeps

- **Absent file, no quests.** The server starts and logs that `config/nusacore-quests.json` does not exist. No quest is
  invented, which is the same rule the guild, tax, and shop configs follow.
- **A bad entry disables only itself.** A missing `title`, an unknown `scope`, a fractional `target`, a guild quest with
  no GP, a reward of nothing, or a duplicate `key` produces one log line naming the entry and its reason. The rest of
  the file still loads and the server still starts. A file that is not valid JSON is rejected whole, with one line.
- **A restart is an update, not a duplicate.** The quest id is a name-based UUID derived from `key`, and the write is an
  upsert on that id. Editing a title, target, or reward in the file changes the stored quest and keeps its progress.
  Changing the `key` creates a new quest with fresh progress.
- **The file owns only what it names.** It never deletes. A `/quest create` quest is untouched by a restart, and a quest
  you remove from the file stays in the database and in `/quest list` until `/quest delete <title>` removes it.
- **Quest storage must be ready.** If the database could not be opened, the file is not applied and the log says so; the
  server does not run with half a quest set.

The file is authoritative over its own entries and nothing else. That is the decision this slice records: a server owner
can edit the file freely, and the only way to remove a quest is the same command that removes any other quest.

## Feedback a player sees

- **Completion** goes to chat: one line with the quest title and what it paid, in the words the player receives it. A
  guild quest's GP is named separately from the Scrip and item bonus that is split among contributors.
- **Progress** goes to the action bar, at most once per player every two seconds. A chat line per block break would bury
  everything else, so the line is transient and rate-limited; `/quest info` is the exact count at any time.
- **Several quests from one event** (GQ-010) are all advanced, but the engine answers with one result, and it prefers a
  completion. A break that finishes one quest and only advances another still tells the player about the completion.

## The command's subject

`/quest create <scope> <kind> <subject|any> <target> <points> <scrip> <minContribution> <title...>`.

The subject is the exact thing the quest counts: a block id for `block_break` and `block_place`, an entity id for
`entity_kill` and `entity_breed`, and an item id for `item_craft`, `item_pickup`, and `item_consume`. It is a required
argument, and `any` is the only way to ask for "count everything". That is deliberate. Before this, the command stored an
objective with no subject, and a quest titled "kill chickens" advanced on every kill — the objective counted any entity
because nobody had said which one. Counting everything is now something the creator has to type.

## What each kind observes

| Kind | Counted by | Subject |
|---|---|---|
| `block_break` | a block a player broke | block id |
| `block_place` | a block a player placed successfully | block id |
| `entity_kill` | a living entity a player killed | entity type id |
| `entity_breed` | a baby produced by two animals a player fed | parent entity type id |
| `item_craft` | the stack a player took from a crafting result slot | item id |
| `item_pickup` | a stack a player picked up from the ground | item id |
| `item_consume` | an item a player finished using, such as food or a potion | item id |
| `admin` | `/quest grant` | free label, never matched |

A stack counts as its size: a shift-click that crafts four planks moves the quest by four, not by one. A pickup that the
inventory refuses is not counted, because the item stays on the ground. Breeding is attributed to the player who fed the
animals; a mob that breeds on its own does not advance anybody's quest.

The subject is completed from the registry the chosen kind matches, so the ids are the ones the game actually uses. An id
that is not in the registry is still accepted (the loader does not check it against the registry) and simply never
matches, which is the same rule `prices` in the shop config follows.

The subject uses a vanilla argument type. That is not a style choice: a custom argument type has to be registered with
vanilla's serializer, and until it is, the server cannot send its command tree to a joining client, so every player is
refused with "Invalid player data". `CommandTreeCheck` verifies the whole tree on every start and logs
`Command tree is serializable: N argument node(s)`, so that failure is one line instead of a broken join.

## Editing a quest

`/quest help` lists the commands with clickable examples: click a line, replace the parts in `<angle brackets>`, press
enter. The list is filtered by permission, so a player never sees an admin template the server would refuse. Tab
completion still fills the fixed values (`scope`, `kind`, registry ids, titles, online players); there is no typo
autocorrection, and an unknown or ambiguous title is refused rather than guessed.

An administrator can change a quest without deleting it, so its progress survives. The title is quoted because it
contains spaces:

```
/quest edit "Starter: Stone Breaker" target 64
/quest edit "Starter: Stone Breaker" points 20
/quest edit "Starter: Stone Breaker" scrip 100
/quest edit "Starter: Stone Breaker" min 2
/quest edit "Starter: Stone Breaker" daily on
/quest edit "Starter: Stone Breaker" active off
/quest edit "Starter: Stone Breaker" title "Starter: Stone and Dirt"
```

`points` and `scrip` change one figure and keep the other, the item list, and the split flag. `active off` stops the quest
counting and hides it from players without deleting anything; `active on` resumes it with its old progress. Changing
`daily` moves the quest to a different cycle, so today's count starts from zero. A title shared by two quests is still
refused rather than guessed.

A quest that comes from `config/nusacore-quests.json` is rewritten by that file on the next restart. Edit the file for
those quests; `/quest edit` is for quests made with `/quest create`.

## The sidebar tracker

The sidebar shows up to three active quests with a title, a count, and a progress bar. It picks a daily quest first
(its progress expires at 00.00 UTC), then a contract the player has taken, then the ordinary quests nearest to
completion. A finished quest disappears from the tracker; the Quest page in `/menu` still lists it as done.

The tracker follows the `nusacore.quest.list` permission, the same node the Quest page uses. A player without it sees
no quest section rather than a misleading empty one. At a very short window the tracker is dropped before the land
panel, so the HUD never spills off the screen.

## Daily quests

`"daily": true` makes a quest count in the UTC day. The day number is the quest's cycle, so the progress row is a
different row tomorrow: yesterday's count cannot complete today's quest, and yesterday's reward cannot be paid twice.
There is no scheduler and no reset job — the cycle is derived from the clock at the moment a signal or a read happens,
which is why a server that was off for two days simply starts the current day.

Daily quests appear on the `/menu` Quest page under the **Harian** tab. Every other quest appears under **Biasa**.
Both lists come from the server, split there, so the client never decides which tab a quest belongs to.

The page and the sidebar show today's progress only. A daily quest that was completed yesterday shows 0 / target today,
which is the point.

## Starter numbers

The three quests shipped in `run/config/nusacore-quests.json` are **starting values, not a decision**: 32 stone for 10 PP
and 50 Scrip, 5 zombies for 10 PP and 75 Scrip, and one administrator grant for 5 PP and 25 Scrip. They exist so a fresh
server has something to break and something to read. Replace them before a real world.

`run/` is gitignored, so that file is not part of the repository. Copy the sample above, or the shipped file on the test
server, when setting up a new one.

## Player contracts

Ordinary players can put a job on the board: `/quest publish <scrip> <kind> <subject|any> <target> <title...>` takes the
reward out of their wallet, `/quest board` lists what nobody has taken, and `/quest take`, `/quest release` and
`/quest cancel` move it. Only the taker's actions advance it, and the escrow is paid once, to that taker. The rules and
the money table are in [`quest-contract.md`](quest-contract.md).

The same board is in `/menu` on the **Kontrak** page, with three tabs. **Papan** lists open contracts with one **Ambil**
button each. **Kontrakku** lists what the viewer took (progress bar, **Lepas**) and what they published (waiting or
`diambil <name>`, **Batalkan** with a second click to confirm). **Pasang** is a five-field form — title, kind, subject,
target, escrow — that shows the balance before and after the escrow, and a publish button that is disabled until the
wallet and the fields are ready. Each page holds at most eight rows from the server and the client paginates four per
screen.

The page never decides whether a contract may move. It draws a button only where the server said the viewer holds the
node, and the four moves re-check permission, ownership, ambiguity and balance inside the quest repository, exactly like
the commands. A title that matches two contracts is refused rather than guessed, because a click cannot be undone.

## What this slice does not do

- No quest acceptance, selection, or cycle reset beyond the daily UTC day. Every offered quest counts from the moment
  it exists.
- No dynamic item budget (GQ-031); item counts are stated directly.
- No GP spending and no guild tree.
- No admin editor in `/menu`. Creating and editing administrator quests stay command-driven; the Quest page is
  read-only for players.
- Contract publishing is player-only in `/menu`; there is no admin contract editor, and `admin`-counted contracts can
  only come from the commands.

## Verification

Unit tests cover the file format (`QuestConfigTest`), the idempotent apply against the real SQLite repository
(`QuestConfigApplyTest`), the message wording (`QuestTextTest`), the progress-line limiter
(`QuestFeedbackThrottleTest`), the tracker's selection rule (`QuestTrackerTest`), the sidebar payload
(`ClaimHudPayloadTest`), and an edit keeping progress while an inactive quest stops counting
(`SqliteQuestRepositoryTest`). The command edit path is exercised end to end in `QuestCommandsTest`. The boot check is the two log lines:

```
Quest storage loaded 3 quest(s)
Quest config config/nusacore-quests.json applied 3 of 3 quest(s)
```

A second start shows `loaded 3` again and `applied 3 of 3` again, which is the evidence that the file updates rather
than duplicates.

What only a real client can show - that the action-bar line appears while mining, that the completion line arrives once,
and that `/quest info` reads clearly - is on the two-player checklist in the `README`.
