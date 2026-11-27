# Handout NusaCore — untuk OpenCode

> **Arsip, bukan petunjuk build terbaru.** Isi dokumen ini ditulis pada era **26.2 → 1.21.11**. Target proyek sekarang **Minecraft 1.21.1** (Fabric Loader `0.20.1`, Fabric API `0.116.18+1.21.1`, Loom `1.17.21`, Java 21, official Mojang mappings). Angka versi 26.2/1.21.11 di bawah adalah catatan sejarah; rujukan pin dan bukti yang berlaku ada di [status kompatibilitas](docs/compatibility.md#minecraft-1211-port-status) serta [checklist tes gabungan](README.md#manual-release-checklist-two-players-one-server).

Status per 2026-10-27. Satu file, digabung dari catatan koordinator dan kedua verifikator.
**Setiap klaim sudah diverifikasi dengan perintah yang tercantum.** Kalau kode tidak cocok dengan
dokumen ini, **percaya kode dan laporkan** — dokumen ini bisa basi.

Repo: `D:\mods\NusaCore` · Spec: `D:\mods\context.md`

> **Angka tes di dokumen ini akan basi.** Angka terakhir yang dilaporkan penulis kode: **290 tes /
> 33 suite / exit 0** (jar `32584FA0…23F8`, 12.172.122 byte) — **belum direproduksi orang lain.**
> **Ukur sendiri** dengan `clean build`, jangan pakai angka di sini.

---

## 0. Aturan kerja — jangan dilanggar

- **Satu penulis, satu build/server pada satu waktu** di checkout ini. Jangan pernah build dan jalankan server bersamaan.
- Jangan `git reset` / `clean` / `checkout` / `commit` tanpa izin pemilik repo. Repo ini berisi puluhan file modified + untracked miliknya.
- Jangan ubah `online-mode` diam-diam. EULA hanya boleh diterima di folder world uji terpisah — **jangan pernah** di world/database live. Jangan deploy ke Crafty.
- **Server live owner di `play.telcraft.my.id:25520` TIDAK BOLEH disentuh.**
- Jangan ubah ACL/permission folder untuk menembus sandbox.
- **Official Mojang mappings, tanpa Yarn.** 1.21.1 masih obfuscated, jadi build memakai `loom.officialMojangMappings()`; sumber tetap memakai nama Mojang native.
- **Verifikasi setiap API ke kelas 1.21.1 asli dengan `javap`.** Jangan menulis API dari ingatan — ini sudah beberapa kali menyebabkan build gagal. Tabel perbedaan 1.21.11 → 1.21.1 ada di `docs/compatibility.md`.
- Mixin config tetap `required: true`, `defaultRequire: 1`. Kegagalan mixin harus berisik, bukan diam-diam membiarkan claim tanpa proteksi.
- Semua teks player-facing ada di `core/message`, bukan hardcoded di kode fitur.
- Selesai kerja: `clean build` hijau, lalu laporkan file yang berubah + jumlah tes + exit code.
- **Bedakan build hijau dari bukti runtime.** Build hijau bukan bukti proteksi bekerja.

---

## 1. Apa ini

Mod Fabric untuk **Minecraft 1.21.1** (client + server), pengganti EssentialsX di server Fabric.
Server-authoritative: server memutuskan semuanya, klien hanya merender state yang disetujui dan
mengirim request yang sudah divalidasi. Java 21, Gradle 9.8.2, Loom 1.17.21, Loader 0.20.1,
Fabric API 0.116.18+1.21.1, SQLite JDBC 3.53.4.0.

### Build

```powershell
$env:JAVA_HOME='C:\Users\Dave\.gradle\jdks\jdk-21.0.12.1+1'
cd D:\mods\NusaCore
.\gradlew.bat clean build --no-daemon
```

`java` **tidak ada di PATH**; `JAVA_HOME` harus diset per proses. Artefak:
`build/libs/nusacore-0.3.5.jar`.

### Membaca kelas 1.21.1 asli

```powershell
$env:JAVA_HOME\bin\javap.exe -p -s -cp <jar> <fully.qualified.Name>
```

Pakai jar hasil remap Loom di `.gradle\loom-cache\minecraftMaven\` (nama direktori memuat versi dan
hash mappings). Jar `minecraft-server-*.jar` mentah dari cache Gradle **obfuscated** dan `javap` gagal
di sana.

### Dependensi tes

Awalnya hanya JUnit 5.14.0. Sekarang **`org.mockito:mockito-core:5.11.0`** sudah ditambahkan sebagai
`testImplementation` (diizinkan eksplisit). Selain itu, tanya dulu sebelum menambah apa pun.

---

## 2. Peta kode

```
src/main/java/com/dave/nusacore/
  core/claim/        ClaimKeys, ClaimService, ClaimStore, ClaimProtection, ClaimCache,
                     ClaimMenuView/State/Inbound, PlayerTickThrottle
  core/message/      Messages, MessageText, ClaimMenuText   ← semua teks player-facing
  core/permission/   PermissionNodes
  core/storage/      batas repository; SQLite ada di core/storage/sqlite
  mixin/             10 mixin, satu per vektor tidak langsung
  network/           ClaimMenuPayload, CloseClaimMenuPayload, ClaimMenuProtocol
  server/            NusaCoreServer, protection/ProtectionHooks, claim/ClaimCommands,
                     claim/ClaimMenuRuntime, storage/ClaimStorageLifecycle, spawn/
src/client/java/com/dave/nusacore/client/   NusaCoreClient, ClaimMenuClient, ClaimMenuScreen
src/test/java/     32+ suite
```

### Yang sudah ada

- Bootstrap lifecycle; `/lobby` dengan countdown 5 detik yang bisa dibatalkan.
- Claim chunk persisten di SQLite: `<world>/data/nusacore-claims.db`. **Satu claim gratis per pemain, lintas semua dimensi.** Claim admin dikecualikan.
- `/claim`, `/unclaim`, `/claim info`, `/trust`, `/untrust`, `/claim admin [remove]`. Setiap perintah hanya didaftarkan kalau namanya bebas.
- Tiga scope trust: `build`, `containers`, `use`. Satu scope tidak pernah menyiratkan yang lain.
- Proteksi untuk: explosion, piston, fluid, fire, hopper, hopper minecart, dispenser, dropper, projectile, entity damage, plus callback Fabric API untuk aksi pemain langsung.
- `/menu` claim screen (dibuka lewat perintah, **bukan** HUD selalu-tampil): lima state (unavailable / wilderness / own / other / admin), update live saat terbuka, node `nusacore.menu.open` (default deny).

---

## 3. Invarian — jangan diubah sendiri

- **Fail closed.** Sebelum load claim awal selesai, dan kapan pun storage gagal dibuka, **setiap** cek proteksi menolak. Cache miss baru dianggap wilderness setelah load sukses. Readiness selalu terpisah dari wilderness.
- **Commit DB sebelum cache dan sebelum sukses.** Write gagal meninggalkan cache apa adanya.
- **Tidak ada disk/DB di tick thread.** Semua storage di satu daemon worker; jalur cek hanya lookup in-memory `(dimension, chunk)`.
- **Wildcard `nusacore.claim.*` / `nusacore.*` tidak boleh diberikan** — ikut memberi `nusacore.admin.bypass` yang melewati semua proteksi.
- **Kebijakan fire (diputuskan owner).** Pemilik atau trusted builder **boleh** menyalakan api di claim-nya sendiri. Api tanpa pemain di belakangnya — spread, lightning, lava, api mob — **ditolak** di dalam claim. **Api mob tidak dianggap mewakili pemain:** blaze, ghast, creeper tidak dapat hak pemilik. Fire yang sudah ada sebelum aturan aktif tidak dimusnahkan, hanya tidak menyebar.
- **PvP sengaja tidak dibatasi** oleh claim. Itu bukan celah, itu keputusan produk.
- Server-authoritative: keputusan di server, bukan klien.

### Konsekuensi kebijakan yang harus kamu tahu

`BaseFireBlockMixin` **selalu** memanggil `canIgnite(null, false, …)` karena `fireIgnite(Entity)`
tidak membawa penyalanya. Jadi **entitas di dalam claim tidak pernah bisa terbakar** — termasuk
berdiri di api yang dinyalakan pemiliknya sendiri. Menyalakan api boleh; apinya tidak akan
menghanguskan blok maupun membakar entitas di claim itu. Ini disengaja dan sudah disetujui,
tapi harus tertulis supaya tidak dilaporkan sebagai bug.

---

## 4. Terbukti vs tidak — pegang ini

| Hal | Status | Bukti |
|---|---|---|
| Build + unit test hijau | **PASS (pada basis 283)** | `clean build --no-daemon` → `BUILD SUCCESSFUL`, 283 tes, 0 gagal, 32 suite — terukur sebelum kelas tes rantai owner masuk. Angka sekarang dilaporkan 290/33, **menunggu reproduksi** |
| Target mixin cocok dengan jar 26.2 asli | **PASS** | `javap` atas setiap member yang di-`@Inject`/`@Shadow` |
| Mixin NusaCore teraplikasi saat runtime | **PASS** | log `Mixing … from nusacore.mixins.json into …`; `Preparing nusacore.mixins.json (10)` |
| Setiap mixin pernah terlihat terpasang | **PASS, dengan catatan provenance** | **8 teraplikasi saat boot** (`FireBlock`, `BaseFireBlock`, `FlowingFluid`, `Dispenser`, `Projectile`, `Hopper`, `Dropper`, `MinecartHopper`). `PistonStructureResolver` dan `ServerExplosion` **hanya** terlihat lewat mod probe yang memaksa `Class.forName`. **Tidak pernah 10 dalam satu run**, dan 2 itu membuktikan "terpasang saat kelas dimuat", bukan "vektornya tersentuh di permainan normal" |
| `ordinal = 1` pada `ServerLevel.setBlock` di `FireBlock.tick` menunjuk spread, bukan umur api | **PASS** | bytecode: `ordinal 0` = `setValue(AGE, …)`, `ordinal 1` = `setWithOffset` → posisi tetangga |
| `checkBurnOut` tidak punya parameter entitas | **PASS** | `javap`: `(Level, BlockPos, int, RandomSource, int)` |
| `/menu` benar-benar dirender | **PASS** | PNG asli: `verifier-evidence/1-menu-wilderness.png`, `2-menu-own-claim.png`, `3-menu-after-unclaim.png` |
| HUD update live tanpa tutup-buka | **PASS** | claim dibuat saat menu terbuka → panel berubah ke "Tanah milikmu / Pemilik: …"; `/unclaim` → kembali "Tanah bebas" |
| Gate permission `/menu` | **PASS** | tanpa node → ditolak; dengan `nusacore.menu.open` → terbuka; setelah revoke → ditolak lagi |
| **Proteksi fire benar-benar bekerja** | **UNVERIFIED** | kontrolnya mati: api di world datar uji tidak menyebar bahkan tanpa claim, jadi A/B tidak membedakan apa pun |
| **Cakupan tes jalur fire** | **PERBAIKAN MASUK, menunggu verifikasi independen** | uji mutasi lama: rantai owner diputus → 283 tes tetap lulus (nol cakupan). Setelah perbaikan: **290 tes**, dan penulis kode melaporkan mutasi `&& false` di cabang `PrimedTnt`/`Projectile` membuat 2 tes merah. **Itu mutasi miliknya sendiri, bukan verifikasi independen** — belum dinyatakan lulus sampai orang lain mengulangnya di titik yang dia pilih sendiri |
| Status menu `OTHER` dan `ADMIN` | **UNVERIFIED** | butuh akun kedua |
| Nama pemilik offline | **BUG diketahui** | kode hanya me-resolve nama kalau pemilik **online**; kalau offline, HUD menampilkan UUID mentah |
| "Data belum tersedia" saat cache gagal, reconnect, teleport dimensi, keterbacaan GUI | **UNVERIFIED** | belum diuji di game |
| "Throttled one open per 10 ticks" | **UNVERIFIED** | angka di README belum diperiksa ulang |
| Biaya tick dengan ratusan claim | **UNVERIFIED** | belum diukur |

**Kesimpulan yang harus dipegang:** mixin *terpasang*, proteksi fire *belum terbukti*.
Jangan pernah menulis "fire protection works" tanpa observasi runtime.

---

## 5. TUGAS 1 (WAJIB — ini alasan slice fire pernah ditolak)

### 5.1 Masalah terukur

Jalur ini tadinya **nol cakupan**: `ClaimProtection.canFire(Level, BlockPos, Entity)` dan penelusuran
rantai owner di dalamnya, plus `ServerExplosionMixin` yang memakainya untuk `createFire`.

**Bukti mutasi yang bisa diulang:** putus rantai owner (ubah resolusi menjadi cast langsung
`instanceof Player`) → `.\gradlew.bat test` → **`BUILD SUCCESSFUL`, 283 tes, 0 gagal**. Rantai owner
putus total dan tidak ada tes yang peduli.

### 5.2 Perbaikan yang sudah masuk (290 tes)

- `ClaimProtection.playerBehind(Entity)` → **`Optional<Entity>`** — static, package-private, bebas game
  state, bisa diuji tanpa server. Ia mengembalikan **entitas pemainnya**, bukan UUID.
- `ClaimProtection.actorOf(Entity)` memakainya lalu membungkus jadi `Subject(uuid, bypass)`; UUID
  diturunkan di lapisan itu, **bukan** di `playerBehind`.
- Alasan ia mengembalikan `Entity`: predikat `bypass` harus ditanyakan ke **pemain**-nya, bukan ke
  TNT-nya. Fabric Permissions API hanya me-resolve entitas yang pemain, jadi menanyakan TNT milik
  admin akan menjawab "denied" dan mencabut bypass-nya diam-diam. **Jangan "perbaiki" ini menjadi
  `Optional<UUID>`** tanpa menambah seam bypass kedua.
- `org.mockito:mockito-core:5.11.0` sebagai `testImplementation`.
- `ClaimProtectionActorChainTest` — 7 kasus: pemain, TNT milik pemain, projectile milik pemain, mob, TNT tanpa pemilik, projectile milik mob, `null`.

**Ketergantungan yang tidak boleh hilang:** `mockito-core:5.11.0` membawa `byte-buddy:1.14.12`, yang
**gagal menginstrumentasi class file Java 25** — semua mock gagal. Diperbaiki dengan memin
`byte-buddy:1.18.16` dan `byte-buddy-agent:1.18.16` **di depan** Mockito di `build.gradle`.
Kalau mesin build pindah atau Mockito dinaikkan, pin ini harus diperiksa ulang, kalau tidak seluruh
suite mock gagal dengan pesan yang menyesatkan.

### 5.3 Definisi selesai — belum tercapai sampai diverifikasi

- **Putus cabang TNT/projectile di `playerBehind` harus membuat minimal satu tes GAGAL.** Buktikan dengan mutasi, bukan dibaca.
- Mutasi harus **tetap compile**. `if (false) { … }` gagal di tahap compile dan itu **bukan bukti
  apa-apa** (percobaan pertama penulisnya jatuh di sini). Pakai bentuk yang compile, misalnya
  `… instanceof Player player && false`.
- **Mutasi penulis kode bukan verifikasi independen.** Ia membuktikan tesnya tidak hampa, bukan
  membuktikan tesnya benar. Verifikator harus mengulang di titik yang ia pilih sendiri, dan melaporkan
  tes mana yang merah.
- `canFire(level, pos, actor)` dengan `actor == null` terukur berbeda dari `actor = pemilik` di dalam claim.
- Jangan menaikkan jumlah tes sebagai bukti. Tes bertambah sambil cakupan tetap nol adalah regresi yang menyamar.

---

## 6. TUGAS 2 — harness runtime dengan kontrol yang hidup

Tanpa ini, semua uji A/B fire tidak sah.

**Yang harus dibuktikan lebih dulu:** api vanilla menyebar di world uji **tanpa claim apa pun**.

- Bahan bakar yang benar-benar mudah terbakar (papan/hay bale/kayu kering), platform padat, tanpa air/hujan.
- `doFireTick true` dan `randomTickSpeed` cukup (16–30) — **dipasang setelah server siap**.
- Tunggu cukup lama (60 detik aman).

Kalau kontrol tanpa claim **tidak** menyebar, **hentikan** — lingkungannya masih salah dan uji claim
tidak membuktikan apa-apa.

### Jebakan yang sudah ditabrak di harness ini

- Api di atas `grass_block` di world datar → **tidak menyebar**, dengan atau tanpa claim.
- Datapack `#load` **tidak bisa** memanggil `gamerule` → `Failed to load function`; satu baris `gamerule` merusak **seluruh** fungsi. Jadi `doFireTick`/`randomTickSpeed` harus dipasang setelah server siap.
- `say` masuk ke konsol/log; `tellraw @a` **tidak** (tanpa pemain online). Probe berbasis datapack wajib pakai `say`.
- Konsol & RCON server mati untuk **semua** perintah (NPE `CommandSourceStack.getLevel()`), bahkan `/seed`.
- Fake player sintetis: `/claim` → `result=0` **bahkan dengan `PermissionSet.ALL_PERMISSIONS`**. Fake player juga buntu, bukan cuma konsol.
- Claim bisa ditanam langsung ke SQLite: `<world>/data/nusacore-claims.db`, tabel `claims (dimension, chunk_x, chunk_z, owner_kind, owner_uuid, flags, created_at)`. Cache memuatnya (`Claim cache loaded 1 claim(s)`). Ini satu-satunya jalur yang berhasil.
- Untuk memicu `claim`/`unclaim` secara sah, pakai **klien MCP dengan akun sungguhan** (endpoint `http://127.0.0.1:8766/mcp`), bukan RCON, bukan fake player.

### Uji A/B yang wajib setelah kontrol hidup

1. Api di luar claim, tetangga di dalam claim → **tidak** ada blok claim terbakar, **tidak** ada api baru di dalam.
2. Api di dalam claim oleh pemilik (flint & steel) → **menyala** dan tetap menyala.
3. Api di dalam claim → **tidak** menyebar keluar ke wilderness.
4. Ledakan: TNT milik pemain vs TNT tanpa pemilik, di area ber-claim, lihat `createFire`.

Catat: perintah persis, output persis, dan **apakah kontrol tanpa claim menyebar**.

---

## 7. Keadaan kode yang harus kamu ketahui

`FireBlockMixin` berisi **empat** injeksi; pada serah-terima awalnya hanya yang pertama dilaporkan:

| # | Baris | Target | Memakai |
|---|---|---|---|
| 1 | `FireBlockMixin.java:41` | `checkBurnOut` HEAD | `canFire(level, pos)` |
| 2 | `FireBlockMixin.java:56` | `getIgniteOdds` RETURN | `canFire(level, target)` |
| 3 | `FireBlockMixin.java:75` | `tick` → INVOKE `checkBurnOut` | `canFireSpread(level, pos)` |
| 4 | `FireBlockMixin.java:93` | `tick` → INVOKE `setBlock` `ordinal = 1` | `canFireSpread(level, pos)` |

- Injeksi #3 dan #4 menahan hal yang **sama** dari dua titik (memasang api vs menyebarkan api) — keduanya sah, tapi wajib dibuktikan tidak saling menutupi saat diuji.
- Injeksi #2 `getIgniteOdds` **belum pernah diuji sama sekali**. Ia **memang** bagian slice fire ini (sudah dikonfirmasi pelaksana), bukan sisa slice sebelumnya — yang salah hanyalah ia tidak masuk daftar file di laporan.
- `BaseFireBlockMixin.java` adalah mixin ke-10, file baru. Lihat §3 untuk konsekuensi kebijakannya.

### Catatan laporan serah-terima

Laporan terakhir hanya memuat **delta satu giliran**, bukan keseluruhan slice. Yang benar-benar
berubah karena slice fire: `core/claim/ClaimProtection.java`, `mixin/FireBlockMixin.java` (4 injeksi),
`mixin/BaseFireBlockMixin.java` (baru), `mixin/ServerExplosionMixin.java` (`createFire` memakai
`canFire(level, pos, source)` dengan `getIndirectSourceEntity()`), dan `resources/nusacore.mixins.json`.

**Perhatian:** `git status` menunjukkan **10 file mixin modified**, tapi hanya `FireBlockMixin` dan
`ServerExplosionMixin` yang disentuh slice ini; sisanya kotor sejak slice sebelumnya. Jangan
menyimpulkan "slice ini menyentuh 10 mixin", dan jangan menyentuh file di luar slice tanpa bertanya.

---

## 8. Open work, urut prioritas

1. **Cakupan tes jalur fire** — perbaikan sudah di tree, **belum lulus uji mutasi**. Ini yang menahan slice.
2. **Buktikan proteksi fire dengan kontrol hidup** (TUGAS 2).
3. **Falling block mendarat di dalam claim.** `FallingBlockEntity.tick()` menulis bloknya lewat pergerakan entity, bukan event pemain. Anvil atau gravel yang jatuh di atas border masih mendarat. **Slice berikutnya.**
4. **Mob block breaking yang melewati block event** (enderman, wither, ravager, modded) lewat `Level.destroyBlock` tanpa pemain, tidak difilter.
5. **Selaraskan `docs/compatibility.md`.** Ia **tidak** basi soal daftar mixin (sudah memuat `BaseFireBlockMixin`, `getIgniteOdds`, `createFire`). Yang basi hanya **angka tes**, dan file itu bertentangan dengan dirinya sendiri: baris 15 menulis 282, baris 103 menulis 276, sementara hasil ukur terbaru **290 tes / 33 suite**.
6. **Bonus:** claim boundary belum dirender; ownership transfer, sub-claim, dan per-claim flag belum ada; nama pemilik offline menampilkan UUID mentah.

---

## 9. Jebakan API 26.2 yang sudah ditabrak (arsip — untuk 1.21.1 lihat tabel di `docs/compatibility.md`)

- `ChunkPos` field-nya **private**.
- `Minecraft` tidak lagi memegang screen aktif: pakai `Gui.screen()` / `Gui.setScreen`.
- `Screen` merender lewat `extractRenderState(GuiGraphicsExtractor, int, int, float)` — bukan signature render lama.
- `CustomPacketPayload.createType(String)` **menggandakan prefix** namespace. Bangun type sebagai `new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("nusacore", "…"))`.
- `ResourceKey.location()` sudah tidak ada; sekarang `identifier()`.
- `FireBlock.checkBurnOut` dan `getIgniteOdds` **tidak punya parameter entitas**, jadi aktor tidak bisa dialirkan lewat keduanya. Titik pembawa aktor untuk fire adalah `ServerExplosion.createFire` (`getIndirectSourceEntity`) dan jalur block-interaction.
- `FireBlock.tick` berisi **tepat dua** `ServerLevel.setBlock`: ordinal 0 = update umur api sendiri (jangan disentuh), ordinal 1 = tetangga yang dinyalakan.
- `Compatibility level JAVA_25 … higher than the maximum level supported (JAVA_13)` di level DEBUG hanya catatan metadata; baris berikutnya tetap menyetel JAVA_25. Bukan kegagalan.

---

## 10. Batas infrastruktur tes

Tes memakai kelas produksi untuk setiap keputusan, tapi **tidak bisa** membuat `ServerLevel`, koneksi
hidup, atau sebagian besar entitas vanilla — jadi tidak bisa membuktikan bahwa jalur vanilla
benar-benar memanggil callback, atau bahwa injeksi terpasang saat runtime. `ServerPlayer` butuh
`MinecraftServer` dan `ServerLevel` hidup; `Level` tidak bisa diinstansiasi di JVM tes. Untuk kasus
seperti itu, ekstrak logika ke fungsi murni (lihat `playerBehind`) atau pakai mock — jangan
melemahkan tes. Apa pun yang butuh world nyata harus dibuktikan di game, dan dilaporkan **terpisah**
dari build hijau.

---

## 11. Tooling di mesin ini

- **Klien + capture (arsip era 26.2):** klien Minecraft 26.2 terisolasi dengan NusaCore + MCP server di
  `D:\DS\2nd Workspace\mcp-client`, endpoint `http://127.0.0.1:8766/mcp`, tool termasuk
  `view_capture` (mengembalikan PNG asli), `client_status`, `sense_screen`.
  Wrapper: `D:\DS\2nd Workspace\tools\mcp_capture.py`; runner stack: `tools/run_proof.ps1`.
  Proses anak dibunuh sandbox ~20 detik setelah tool call selesai, jadi server dan klien harus
  dijalankan di dalam job background yang menahan.
  Singleplayer tidak bisa (sesi offline ditolak 401 "Invalid Session") — klien harus join server
  lokal dengan `online-mode=false`.
- **Pencarian:** tool `web_search` kena rate-limit 429. Wrapper DuckDuckGo yang bekerja ada di
  `D:\DS\2nd Workspace\tools\ddgs_search.py`; ia butuh retry, sekitar 92% sukses per kueri.

### Jebakan saat menjalankan server uji

- Konsol dan RCON mati dengan NPE tingkat loader (`CommandSourceStack.getLevel()` null untuk **setiap** perintah). Kendalikan lewat pemain sungguhan.
- H2 LuckPerms bisa korup di direktori uji yang disalin dan akan memutus pemain saat join (`User.hasTableRight`); hapus database H2 di folder uji supaya dibuat ulang.
- Klien hanya jalan kalau `gameDir`-nya bisa ditulis (log4j gagal membuka log, crash report pun tidak bisa disimpan).

---

## 12. Checklist penyerahan

- [ ] `.\gradlew.bat clean build --no-daemon` → exit 0, sebutkan jumlah tes **yang kamu ukur sendiri**.
- [ ] Uji mutasi **milikmu sendiri** di titik **yang kamu pilih**: putus cabang TNT atau projectile di `playerBehind` dengan mutasi yang **tetap compile** → **ada** tes yang gagal. Tempel output-nya. Muat penulis kode tidak dihitung.
- [ ] Daftar file yang **benar-benar** berubah (`git status`) — cocokkan dengan laporan, jangan kurang.
- [ ] Kontrol api tanpa claim menyebar → baru uji A/B fire.
- [ ] Laporan memisahkan **PASS / FAIL / UNVERIFIED** secara eksplisit.
