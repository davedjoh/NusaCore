# Fase 1: Currency dan Scrip ledger

Status: implementasi fase 1 (code present), baseline GQ-056; documentation reconciled 2026-11-10. This is a scope/contract record, not a claim of deployed acceptance.

Dokumen ini membatasi fase coding pertama setelah rencana Guild dan Quest disetujui. Fase ini membangun fondasi ekonomi yang akan dipakai guild, tax dan quest. Saat fase ini ditulis, guild, quest, tax collection, shop, transfer antar pemain, dan halaman menu belum ada; semuanya sudah menyusul di fase berikutnya, termasuk `/pay` dan halaman Profil (GQ-082).

## Kontrak yang dibawa dari rencana

- Nama tampilan mata uang: **Scrip**.
- Satu wallet per pemain.
- Nilai wallet integer `long`, saldo awal 0, dan saldo tidak boleh negatif.
- Scrip masuk pada versi awal melalui reward quest, admin grant, dan reward referral qualified satu kali. Quest dan referral belum diimplementasikan di fase ini, tetapi ledger harus bisa menerima transaksi dari keduanya.
- Mutasi saldo dicatat sebagai transaksi durable.
- Tax menjadi tax sink pada fase berikutnya. Ledger menyediakan reason/reference untuk mencatat sink tanpa membuat wallet treasury.
- Server authoritative, SQL hanya di `core/storage`, dan disk I/O tidak berjalan di tick thread.

## Scope fase ini

### Domain

`CurrencyService` menyediakan:

- membaca saldo pemain dari cache setelah storage siap;
- memberi perubahan positif atau negatif melalui satu operasi atomic;
- menolak saldo akhir negatif dan overflow integer;
- memakai operation UUID agar duplikasi operasi dapat dideteksi;
- mengembalikan receipt dengan saldo sebelum/sesudah dan penanda replay.

`CurrencyMutation` memiliki:

- player UUID;
- signed integer delta yang tidak boleh 0;
- `operationId` UUID wajib;
- reason wajib dari registry internal;
- `reference` opsional untuk quest, referral, tax atau guild pada fase berikutnya;
- `occurredAt` wajib dan disimpan sebagai metadata audit saat pertama kali diterapkan; timestamp berbeda pada retry intent yang sama bukan konflik.

Reason dan reference tidak menjadi teks mentah yang ditampilkan ke pemain. Teks command tetap melalui `core/message`.

### Storage

Fase ini memakai database terpisah `data/nusacore-currency.db`, supaya repository currency tidak mengambil alih worker claim yang sudah stabil. Schema currency memiliki:

- `currency_wallets(player_uuid PRIMARY KEY, balance INTEGER NOT NULL CHECK (typeof(balance) = 'integer' AND balance >= 0))`;
- `currency_transactions(id, operation_id UNIQUE, player_uuid, delta, balance_before, balance_after, reason, reference, occurred_at)`; integer balance/delta columns have `typeof(...)= 'integer'` checks;
- index untuk player dan waktu transaksi;
- schema version sendiri dan migration yang grow-only.

Replay identity is the globally unique operation UUID plus player, signed delta, reason and reference. `occurredAt` records first-application audit time and is excluded from conflict comparison. A semantic retry returns `REPLAYED` with the original before/after receipt; it does not rewrite the ledger row. Reusing the operation ID with changed intent remains `IDEMPOTENCY_CONFLICT`. The cache is updated only for a newly applied mutation, so replaying an older receipt cannot roll it back. A wallet change and its ledger row are atomic within the currency database only; claim or guild state in separate databases is not included.

### Commands

Fase ini menambahkan command berikut jika nama belum dipakai:

- `/scrip`: membaca saldo pemain sendiri; permission `nusacore.currency.balance`;
- `/scrip grant <player> <amount>`: admin grant positif; permission `nusacore.currency.admin.grant`;
- `/pay <player> <amount>`: antar-pemain, dua langkah; permission `nusacore.currency.pay`.

Grant hanya menerima amount positif. Command tidak memberi operator bypass; permission provider tetap default-deny. Target grant adalah pemain online pada fase ini. Admin grant memakai operation UUID server-generated per command execution. Storage loading/unavailable, success, overflow and other mutation outcomes are rendered through `core/message`; negative grant is rejected by the positive Brigadier argument.

`/pay <player> <amount>` moves Scrip between two online players. The first form prints the receiver's profile (name, NusaID, guild) and a clickable confirmation carrying a one-time operation id and the receiver's UUID; nothing is written until that click runs `/pay ... confirm <id> <uuid>`. The write is one transaction in `SqliteCurrencyRepository.transferNow`: the sender row (`TRANSFER_OUT`, reference `to:<uuid>`) and the receiver row (`TRANSFER_IN`, reference `from:<uuid>`) commit together with both wallets, and the receiver's operation id is derived from the sender's, so a retried click replays the original pair instead of moving Scrip twice. There is no amount cap and no fee (GQ-079, GQ-061). Self-payment and an offline target are refused before the write; insufficient funds and overflow roll the whole transaction back. The `/menu` Profil page offers the same transfer for a listed online player with a fresh operation id per payment, and reuses the same service call.

The later NusaHUD sidebar reads the same committed balance as `/scrip`, for the viewer only and only with both `nusacore.hud.land` and `nusacore.currency.balance`. It does not add wallet actions or modify the ledger.

### Lifecycle

`CurrencyStorageLifecycle` membuka database asynchronously saat server starting, menyediakan service hanya sebagai view yang belum ready sampai schema/open selesai, lalu menutup repository pada server stopping. Cache saldo diaktifkan hanya setelah transaksi durable selesai. Readiness failure fail-closed: saldo belum dianggap 0 sebagai bukti storage kosong.

## Non-goals fase ini

- harga guild, refund disband, title/description fee;
- tax invoice, grace, suspended claim, atau autodebit;
- PP, GP, quest reward delivery, item valuation;
- guild wallet, treasury, shop, player transfer di luar `/pay`;
- Scrip UI di halaman Guild/Quest.

## Verification and limitations (2026-11-10)

- Latest available on-disk JUnit XML records 376 tests, 0 failures, 0 errors and 0 skipped, timestamped 2026-11-10T00:23:22.898Z–00:23:34.878Z. This is an existing report, not a test run performed for this documentation update.
- `SqliteCurrencyRepositoryTest` covers durable grant/debit, restart load, semantic replay with timestamp differences, original audit timestamp retention, intent conflicts and queued accepted operation answered `CLOSED` on close. `CurrencyServiceTest`, `CurrencyStorageLifecycleTest`, `ScripCommandsTest`, `CurrencySchemaTest` cover their named service/lifecycle/command/schema behavior.
- Schema v1 explicitly constrains integer storage types for wallet balance and ledger delta/before/after; no migration beyond schema v1 is present. The constraint is applied when a fresh DB is created; an existing DB already marked v1 is returned unchanged by `CurrencySchema.apply`. Before deployment to existing currency DBs or tax use, decide and verify a safe migration/rebuild strategy rather than assuming those DBs gained the checks.
- `SqliteCurrencyRepository.close()` interrupts worker tasks and completes queued/pending futures as `CLOSED`; it is not a guarantee that every accepted write drains durably. For an interrupted already-running operation, the outcome may be unknown and must be retried with the exact same persisted mutation identity only after the idempotency path is validated.
- **Reproduced then fixed (2026-11-10):** the original isolated probe showed same-argument `change(...)` replay conflicted on generated `occurredAt`. Targeted tests now verify public service replay against SQLite across repository reopen, one ledger row and preservation of the first timestamp, plus changed-intent conflict. No production tax/payment API was added.
- **Reproduced then fixed (2026-11-10):** the original probe showed `close()` left `ready()` and cached balance visible; a controlled queued-executor case also reproduced late load activation after close. Service close now clears readiness/cache immediately, completes accepted futures `CLOSED`, and fences queued activation. Tests also cover close after durable write before cache activation and failed-load fencing. If a write committed before close but its server activation had not run, service result is `CLOSED` with outcome possibly unknown; reconcile by retrying the same semantic operation ID. These checks are unit/integration seam evidence, not dedicated-server acceptance.
- Currency schema v1 has `typeof(...)= 'integer'` checks for wallet balance and ledger numeric fields, but `CurrencySchema.apply` returns unchanged for a DB already marked at current v1. Existing v1 databases therefore do not acquire these checks automatically; deployment/tax use needs a reviewed migration/rebuild path and compatibility test.
- The bounded compatibility server smoke is historical and is not currency command, payment, or tax acceptance. No current live dedicated-server currency/LuckPerms verification is claimed.

## Acceptance criteria

- Saldo baru terbaca sebagai 0 setelah storage siap, bukan sebelum itu.
- Grant positif durable dan terbaca setelah repository restart.
- Debit atomic gagal tanpa perubahan jika saldo tidak cukup.
- Dua operasi berbeda pada player yang sama terserialisasi dan tidak kehilangan update.
- Replay the same semantic intent with an operation ID does not duplicate balance or ledger row, even when retry timestamp differs or the repository is reopened; the original audit timestamp and receipt are retained.
- Reuse operation ID with a different player, delta, reason or reference is rejected as idempotency conflict.
- Overflow, delta 0, negative grant, UUID/key/reason/reference yang terlalu panjang ditolak sebelum SQL.
- Storage work berjalan di worker, bukan thread pemanggil.
- Permission tanpa provider menolak balance dan grant.
- Service shutdown makes readiness false and balance unavailable, completes accepted service futures with `CLOSED`, and fences queued server-thread activations. Repository shutdown answers queued/pending futures with `CLOSED`; a running task can be interrupted with uncertain durable outcome, so this is not described as a full drain.
- Unit, schema, repository, service dan command-shape tests lulus bersama suite yang ada.
