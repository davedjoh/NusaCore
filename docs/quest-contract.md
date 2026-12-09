# Player contracts

A contract is a quest one player writes for others and pays for up front. It exists because the server asked for it:
ordinary players should be able to put a job on the board, not only administrators. The money rule is the reason the
design is shaped this way — a reward that the server invents would be a Scrip printer with a command in front of it.

## The rule

1. A publisher writes a contract and pays its reward **at publish time**. That Scrip leaves their wallet immediately and
   is held by the server as escrow.
2. The contract is offered on the board. **One** player may take it, first come first served. Taking is atomic: two
   players racing for the same contract cannot both win.
3. Only the taker's progress counts. The publisher's own actions never advance their own contract.
4. On completion the escrow is paid to the taker and the contract closes. No Scrip is created anywhere in this flow.
5. The taker may release a contract, and the publisher may cancel one. Either action returns the contract to the board
   (release) or refunds the publisher (cancel). A completed contract cannot be cancelled.

Point 2 is the whole feature: a contract is a race, not a shared task. That is what makes "first to finish" meaningful
and what stops a contract from paying several people out of one purse.

## What a contract is not

- Not a guild quest. Guild progress is shared; a contract has exactly one owner of its progress.
- Not an administrator quest. `/quest grant` does not exist for contracts, because a publisher who could hand out
  progress could pay themselves.
- Not free of cost. There is no way to publish without paying, and there is no server-funded reward.

## Money

| Step | Wallet movement | Ledger reason |
|---|---|---|
| Publish | publisher −escrow | `QUEST_ESCROW` |
| Complete | taker +escrow | `QUEST_REWARD` |
| Cancel or release-to-cancel | publisher +escrow | `QUEST_ESCROW_REFUND` |

Escrow is stored on the contract row, not recomputed from a config value, so a later price change cannot alter a
contract that is already on the board. Every movement carries a deterministic operation id derived from the contract
and the step, so a retried request is answered from the ledger instead of paying twice.

If the publisher's wallet cannot cover the reward, publishing is refused and nothing is written. A refund is refused
while the contract is completed, because the money already belongs to the taker.

## Commands

```
/quest publish <scrip> <block_break|block_place|entity_kill|entity_breed|item_craft|item_pickup|item_consume> <subject|any> <target> <title...>
/quest board
/quest take <title>
/quest release <title>
/quest cancel <title>
```

`subject` follows the same rule as `/quest create`: an exact namespaced id, or `any` for any subject. A contract cannot
be `admin`-counted, because only an administrator may grant progress.

The same five moves are on the `/menu` **Kontrak** page (**Papan**, **Kontrakku**, **Pasang**). The page is a thin
client over these commands: it sends the title, or `kind|target|escrow|subject|title` for a publish, and the repository
re-checks every rule. A title matching more than one contract is refused, not guessed.

## Permissions

| Node | What it allows |
|---|---|
| `nusacore.quest.publish` | `/quest publish` |
| `nusacore.quest.take` | `/quest board`, `/quest take`, `/quest release` |
| `nusacore.quest.cancel` | `/quest cancel` |

All are default-deny like every NusaCore node. `nusacore.quest.publish` is safe to grant to players precisely because
publishing costs money and pays exactly one taker.

## Storage

Contracts live in the same quest tables as administrator quests, with three extra columns on `quests`: `publisher_id`,
`escrow_scrip`, and `taken_by`. A contract is `OPEN` while `taken_by` is null, `TAKEN` while it is set and the progress
row is incomplete, and `COMPLETED` once the progress row completes. The escrow and the wallet movements commit in one
transaction, because both live in the economy database.

## Status

Implemented. The commands above exist under `/quest`, the row lives in the shared quest table (schema version 3), and
every rule in this file is enforced inside the wallet transaction. All three nodes are default-deny, so a server that
wants player contracts has to grant them:

```
lp group default permission set nusacore.quest.publish true
lp group default permission set nusacore.quest.take true
lp group default permission set nusacore.quest.cancel true
```

`/quest board` lists only the contracts nobody has taken. A contract that is taken, finished, or cancelled disappears
from that list; a finished one stays in the database so its payout can still be read.

## Not implemented

- Contract expiry. A contract stays on the board until a player takes it, or the publisher cancels it.
- A second taker, a shared contract, or a split reward.
- Contract categories, search, or a GUI board. The board is chat lines, like `/quest list`.
- Item rewards on a contract. The escrow is Scrip only, because items cannot be held as escrow without a container.
- Reputation or a completion count per publisher.
