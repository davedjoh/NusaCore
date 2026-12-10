# Perencanaan Guild dan Quest NusaCore

Status: approved product-decision log and phase baseline GQ-056; status reconciled 2026-11-10. This is a specification, not an implementation checklist or proof that planned features exist.

Dokumen ini mencatat istilah dan keputusan produk yang sudah disepakati selama perencanaan guild dan quest. Status **Keputusan** berarti sudah disetujui. Status **Terbuka** berarti belum boleh dianggap sebagai aturan implementasi. Status **Usulan** berarti rekomendasi yang masih menunggu persetujuan.

Dokumen ini melengkapi PRD Architecture v2, terutama fase guild dan quest. Keputusan di sini menetapkan kontrak produk, bukan bukti kode. Current code has the phase-one currency/Scrip foundation documented in [`currency-ledger.md`](currency-ledger.md); guild, quest, and tax collection remain unimplemented. Claim and menu code predate these phases.

## Arah produk

Guild berfokus pada survival kooperatif. Quest versi pertama mencakup quest personal dan quest guild. Quest yang dikerjakan sekarang hanya dibuat admin. Kontrak antar pemain direncanakan sebagai kemungkinan jangka panjang, tetapi implementasinya menunggu hasil voting pengguna.

## Istilah kerja

Istilah berikut dipakai dalam diskusi. PP, GP, dan uang belum dikunci sebagai kontrak data final.

- **PP, Personal Points:** progres personal yang berfungsi seperti XP.
- **GP, Guild Points:** progres milik guild yang dikumpulkan untuk guild tree.
- **Uang:** saldo ekonomi yang dipakai untuk pembelian dan perubahan guild.
- **Owner:** pemilik guild dengan hak konfigurasi dan ekonomi yang lebih tinggi.
- **Member:** anggota guild biasa. Member dapat melihat informasi guild dan mengundang pemain, tetapi hak mutasi lain masih mengikuti keputusan di bawah.
- **Guild About:** informasi guild yang dapat dilihat Member. Member tidak dapat mengubahnya.
- **Guild tree:** pilihan atau teknologi guild yang dapat memberi reward atau kemampuan. Owner dapat mengelolanya; Member hanya dapat melihatnya.
- **Kontribusi:** catatan aktivitas anggota yang dihitung terhadap guild. Sumber dan rumusnya masih terbuka.

## Keputusan yang sudah disepakati

### GQ-001: Rencanakan sebelum implementasi

- Tanggal: 2026-11-06.
- Guild dan quest direncanakan terlebih dahulu sebelum implementasi.
- Setiap keputusan berikutnya dicatat dengan ID, status, alasan dan dampaknya.

### GQ-002: Catat setiap kesepakatan

- Tanggal: 2026-11-06.
- Istilah, aturan dan batas yang disepakati dicatat segera.
- Usulan dan pertanyaan terbuka tidak ditulis sebagai aturan yang sudah final.

### GQ-003: Guild untuk survival kooperatif

- Tanggal: 2026-11-06.
- Guild menjadi kelompok untuk kerja sama survival dan tujuan bersama.
- Pilihan ini belum menetapkan hubungan guild dengan klaim, PvP atau kompetisi wilayah.

### GQ-004: Quest personal dan guild pada versi pertama

- Tanggal: 2026-11-06.
- Quest personal memiliki progres per pemain.
- Quest guild memiliki progres bersama per guild.
- Pemain tanpa guild tetap dapat menjalankan quest personal.

### GQ-005: Quest admin sekarang, kontrak pemain menunggu voting

- Tanggal: 2026-11-06.
- Versi pertama hanya mengimplementasikan quest yang dibuat admin.
- Arah jangka panjang dapat mencakup quest admin dan kontrak antar pemain.
- Kontrak antar pemain menunggu hasil voting pengguna. Escrow, pembayaran, pembatalan dan penyelesaian kontrak belum boleh diimplementasikan.

### GQ-006: Reward quest berupa uang dan/atau item

- Tanggal: 2026-11-06.
- Quest admin dapat memberi uang, item atau kombinasi keduanya sesuai konfigurasi quest.
- Currency dan pemberian item menjadi dependensi quest.
- Inventory penuh, disconnect, restart dan pencegahan hadiah ganda masih perlu dirinci.

### GQ-007: Uang dan item tetap menjadi reward quest

- Tanggal: 2026-11-07.
- Rekomendasi untuk menunda uang umum dari quest ditolak.
- Rancangan tetap membawa uang dan item bersama PP dan GP.
- Pemetaan akhir setiap reward ke scope quest masih perlu dirinci.

### GQ-008: Reward personal memakai pool PP, uang dan item

- Tanggal: 2026-11-07.
- Personal quest boleh memberi PP, uang, item atau kombinasi valid dari ketiganya.
- Admin tidak wajib memberi ketiga jenis reward pada setiap personal quest.
- UI hanya menampilkan reward yang benar-benar dikonfigurasi.

### GQ-009: Reward guild memakai GP wajib dan bonus opsional

- Tanggal: 2026-11-07.
- Setiap guild quest wajib memberi GP sebagai reward utama.
- Uang dan/atau item dapat ditambahkan sebagai bonus opsional.
- Penerima bonus uang/item dan aturan pembagiannya masih terbuka.

### GQ-010: Satu aktivitas dapat memajukan dua scope

- Tanggal: 2026-11-07.
- Satu aktivitas boleh memajukan personal quest pemain dan guild quest guildnya apabila objective cocok.
- Progres, status selesai dan idempotency dicatat terpisah.
- Satu event tidak boleh dihitung dua kali untuk quest yang sama.

### GQ-011: Dashboard guild berpusat pada kontribusi anggota

- Tanggal: 2026-11-07.
- Dashboard guild menampilkan daftar atau leaderboard anggota berdasarkan kontribusi mereka.
- Sistem membutuhkan ledger kontribusi yang dapat diaudit.
- Sumber kontribusi, periode, tie-breaker, visibilitas dan pengurangan kontribusi masih terbuka.

### GQ-012: Area Manage Guild dikendalikan Owner

- Tanggal: 2026-11-07.
- Owner memiliki area Manage Guild.
- Member dapat melihat Guild About, tetapi tidak dapat mengubahnya.
- Role perantara seperti Officer belum masuk versi pertama.

### GQ-013: Perubahan identitas guild memakai biaya uang

- Tanggal: 2026-11-07.
- Mengubah guild title atau guild description membutuhkan uang.
- Sumber saldo, biaya masing-masing perubahan, konfirmasi dan refund transaksi gagal masih terbuka.

### GQ-014: Disband memiliki refund di bawah harga pembelian

- Tanggal: 2026-11-07.
- Guild dapat di-disband.
- Disband mengembalikan uang dengan nilai lebih rendah dari harga pembelian awal.
- Formula refund, penerima, biaya yang hangus, asset/progres setelah disband dan idempotency masih perlu dirinci.

### GQ-015: Invite memiliki sistem referral Member

- Tanggal: 2026-11-07.
- Alur invite guild memiliki referral untuk Member.
- Invite atau accept invite tidak langsung memberi reward.
- Status referral harus dapat membedakan invited, accepted, qualified, rewarded, expired dan invalid.

### GQ-016: Guild tree hanya dapat diubah Owner

- Tanggal: 2026-11-07.
- Owner dapat mengelola pilihan guild tree.
- Member hanya dapat melihat guild tree.
- Arti mengelola, biaya GP/uang, reset dan efek node masih terbuka.

### GQ-017: Biaya guild dibayar dari saldo pribadi Owner

- Tanggal: 2026-11-07.
- Pembelian guild dan biaya perubahan title/description dibayar dari saldo pribadi Owner.
- Guild belum memiliki kas bersama dalam rancangan ini.
- Biaya tree, invite dan bonus quest belum otomatis menjadi biaya uang.

### GQ-018: Satu guild per pemain pada versi pertama

- Tanggal: 2026-11-07.
- Seorang pemain hanya boleh menjadi anggota satu guild pada satu waktu.
- Quest guild, GP, kontribusi, referral dan nametag memiliki satu konteks guild aktif.
- Cooldown pindah guild, rejoin dan aturan transisi masih terbuka.

### GQ-019: Role awal dan referral yang gated

- Tanggal: 2026-11-07.
- Versi pertama hanya memiliki Owner dan Member.
- Officer ditunda ke update berikutnya.
- Member boleh mengundang pemain.
- Reward referral menunggu qualifying activity.

### GQ-020: Referral qualified melalui kontribusi guild quest

- Tanggal: 2026-11-07.
- Referral menjadi qualified ketika pemain yang diundang memberi kontribusi yang tercatat pada setidaknya satu guild quest setelah bergabung.
- Kontribusi sebelum join, kontribusi setelah leave, batas minimum dan reward referral masih terbuka.

### GQ-021: Kick hanya oleh Owner

- Tanggal: 2026-11-07.
- Hanya Owner yang dapat mengeluarkan Member.
- Member tetap dapat mengundang, tetapi tidak dapat kick.

### GQ-022: Owner dapat mentransfer ownership

- Tanggal: 2026-11-07.
- Owner boleh mentransfer ownership kepada Member lain.
- Transfer harus eksplisit, dikonfirmasi, atomic dan ditujukan kepada Member aktif.
- Setelah transfer, target menjadi Owner dan pengirim menjadi Member.

### GQ-023: Leave, kick, referral dan progres guild

- Tanggal: 2026-11-07.
- Member boleh leave.
- Owner tidak boleh leave tanpa transfer ownership atau disband.
- Kontribusi yang sudah tercatat tidak dihapus.
- Referral yang sudah qualified tetap valid.
- Referral pending menjadi invalid ketika target leave atau di-kick.
- Progres guild quest tetap milik guild.

### GQ-024: Batas anggota tetap dari server

- Tanggal: 2026-11-07.
- Semua guild memakai satu batas anggota tetap dari server.
- Versi pertama tidak memiliki ekspansi slot berbayar.
- Invite atau accept harus ditolak ketika guild penuh.

### GQ-025: Satu harga global untuk membuat guild

- Tanggal: 2026-11-07.
- Semua guild dibuat dengan satu harga pembelian global.
- Owner membayar dari saldo pribadinya.
- Kapasitas anggota tidak mengubah harga.
- Harga pembelian yang tercatat menjadi dasar refund, bukan nilai konfigurasi terbaru jika harga berubah.

### GQ-026: Integer wallet per pemain

- Tanggal: 2026-11-07.
- Ekonomi uang memakai satu wallet per pemain dengan nilai integer.
- Saldo awal pemain adalah 0 dan saldo tidak boleh negatif.
- Mutasi saldo dicatat sebagai transaksi.
- Pembelian, biaya perubahan, reward uang dan refund harus atomic serta dapat diaudit.
- Nama mata uang ditetapkan di GQ-027 dan sumber Scrip di GQ-028. Format tampilan dan aturan operasional admin grant masih terbuka.

### GQ-027: Nama mata uang adalah Scrip

- Tanggal: 2026-11-07.
- Nama tampilan resmi saldo integer adalah **Scrip**.
- Scrip dipakai untuk wallet, harga guild, biaya perubahan, reward uang, dan refund.
- Token internal, pluralisasi, format angka, dan label bahasa lain masih terbuka.

### GQ-028: Sumber Scrip v1 dan perdagangan pada update berikutnya

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Pada versi pertama, sumber Scrip baru hanya reward quest, admin grant, dan reward referral qualified satu kali seperti GQ-038. Aktivitas survival tidak langsung menghasilkan Scrip di luar reward quest atau referral yang memenuhi syarat.
- Arah update berikutnya: shop NPC, shop pemain, penjualan item ke NPC, dan penjualan item ke pemain. Keempatnya belum termasuk implementasi versi pertama.
- Dasar: Pengguna membatasi sumber Scrip saat ini dan menyebut empat bentuk perdagangan sebagai upcoming update.
- Dampak: Nilai reward quest, harga pembelian guild, dan biaya perubahan perlu diseimbangkan bersama. Harga, stok, sumber dana NPC, alur perdagangan pemain, dan pengiriman item masih perlu dirancang.
- Refund disband dari GQ-014 tetap berlaku sebagai pengembalian sebagian biaya pembelian. GQ-028 tidak membatalkannya dan tidak menetapkan fitur transfer langsung antar pemain.

### GQ-029: Bonus guild quest untuk kontributor

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Bonus Scrip dan item dari guild quest menjadi hak anggota yang memenuhi syarat kontribusi pada quest tersebut. GP tetap menjadi milik guild sesuai GQ-009.
- Dasar: Pengguna memilih Kontributor ketika ditanya penerima bonus guild quest.
- Dampak: Penerima bonus ditentukan dari kontribusi pada quest terkait. Pilihan ini hanya mengunci penerima, bukan rumus pembagian atau pengiriman hadiah.
- Terbuka: Batas minimum kontribusi, total bonus per quest versus per penerima, pembagian Scrip dan item, pembulatan, waktu penetapan penerima, serta hak bonus jika anggota leave/kick/offline sebelum hadiah diterima. Retensi histori kontribusi di GQ-023 belum menentukan hak bonus pada kondisi tersebut.

### GQ-030: Total bonus Scrip tetap, dibagi proporsional

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Admin menetapkan satu total bonus Scrip untuk satu penyelesaian guild quest. Total tersebut dibagi proporsional menurut kontribusi pada quest itu kepada kontributor yang memenuhi syarat. Jumlah penerima tidak memperbesar total bonus.
- Dasar: Pengguna memilih model proporsional pada halaman perbandingan pembagian bonus Scrip, lalu meminta melanjutkan perencanaan.
- Dampak: Bobot pembagian berasal dari kontribusi pada quest terkait, bukan ranking kontribusi lifetime. Bagian ideal seorang penerima adalah total bonus dikalikan kontribusinya, dibagi jumlah kontribusi seluruh penerima yang lolos syarat. Pembayaran aktual harus berupa integer sesuai GQ-026.
- Batas keputusan: Contoh 1.200 Scrip dan kontribusi 60/30/10 pada halaman pilihan hanya ilustrasi, bukan nilai reward atau batas kontribusi yang ditetapkan. Keputusan ini tidak menetapkan pembagian item.
- Terbuka: Bobot objective, syarat minimum, waktu penetapan penerima, pembulatan dan sisa Scrip, kondisi tanpa penerima yang lolos, serta hak bonus saat leave/kick/offline.

### GQ-031: Bonus item dinamis berbatas

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Masalah yang ingin diselesaikan: Jumlah kontributor dapat berubah, sementara item langka dan ekonomi server tidak aman jika hadiah membesar tanpa batas.
- Keputusan: Item reward pool bersifat dinamis dengan formula `item_budget = min(base_budget + eligible_contributors * contributor_bonus, max_budget)`. `item_budget` adalah unit nilai konfigurasi, bukan saldo pemain dan bukan konversi otomatis ke Scrip.
- Pada v1, valuation provider memakai tabel item yang ditentukan admin. Pada update perdagangan, provider dapat diganti dengan harga resmi NPC atau harga pasar pemain. Nilai perlu di-snapshot saat quest aktif agar perubahan harga atau manipulasi market tidak mengubah quest yang sudah berjalan.
- Total Scrip tetap mengikuti GQ-030. Item budget adalah budget terpisah dan jumlah item tidak boleh melewati cap.
- Item stackable dapat dibagi memakai unit integer dan bobot kontribusi. Item non-stackable atau item langka perlu aturan pemilihan penerima tersendiri, karena satu item tidak dapat dibagi menjadi pecahan.
- Dasar: Pengguna memilih untuk mengunci model item dinamis berbatas dengan tabel valuasi admin pada v1 dan provider harga shop pada update mendatang.
- Dampak: Reward mengikuti jumlah kontributor yang memenuhi syarat, tetapi ekonomi memiliki batas atas. Shop tidak menjadi dependensi v1. Engine reward membutuhkan interface valuation provider agar sumber nilai bisa diganti tanpa mengubah quest tracker.
- Terbuka: Nilai `base_budget`, `contributor_bonus`, `max_budget`, bobot item, minimum kontribusi, pembagian integer, sisa budget, dan aturan item langka.

### GQ-032: Pembagian item proporsional dan weighted draw

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Item stackable dibagi menurut bobot kontribusi dengan pembulatan integer yang deterministik. Item non-stackable atau langka dibagikan melalui weighted draw berdasarkan kontribusi yang dapat diaudit.
- Dasar: Pengguna memilih Proporsional + weighted draw.
- Dampak: Sistem perlu menyimpan quest completion ID, snapshot kontributor/bobot, seed atau bukti undian, hasil alokasi, dan status delivery. Item yang tidak dapat langsung dikirim menjadi pending reward, bukan dijatuhkan ke tanah atau hilang. Detail formula pembulatan, tie-breaker, seed, dan inventory penuh masih terbuka.

### GQ-033: Eligibility memakai minimum kontribusi per quest

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Kontributor harus mencapai minimum kontribusi pada quest tersebut untuk menerima bonus guild quest. Kontribusi sebelum join guild tidak dihitung. Join menjelang selesai tidak otomatis memberi hak reward.
- Dasar: Pengguna memilih Minimum kontribusi per quest.
- Dampak: Quest definition atau server policy harus menyediakan ambang eligibility. Kontributor di bawah ambang tidak masuk pembagian Scrip atau weighted draw. Nilai ambang, apakah absolut atau persentase, dan aturan jika tidak ada penerima masih terbuka.

### GQ-034: Leaderboard memiliki lifetime dan season

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Dashboard guild menampilkan kontribusi lifetime dan kontribusi season aktif. Reset season tidak menghapus histori lifetime.
- Dasar: Pengguna memilih Lifetime + season.
- Dampak: Ledger harus dapat mengagregasi dua periode. Season aktif, waktu reset, siapa yang boleh reset, dan tie-breaker masih terbuka. Eligibility reward tetap memakai kontribusi per quest dari GQ-033, bukan ranking leaderboard.

### GQ-035: Sumber kontribusi v1 adalah guild quest dan referral

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Kontribusi leaderboard pada versi pertama berasal dari kontribusi guild quest dan referral yang memenuhi aturan referral. Aktivitas survival lain seperti mining, farming atau building belum masuk sumber kontribusi v1.
- Dasar: Pengguna memilih Guild quest + referral.
- Dampak: Qualified referral dari GQ-020 menjadi event kontribusi yang dapat masuk lifetime dan season leaderboard. Besaran kontribusi referral, apakah hanya pengundang atau juga pemain yang direferensikan yang mendapat kontribusi, serta pencegahan kontribusi ganda masih terbuka.

### GQ-036: Kredit kontribusi referral hanya untuk pengundang

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Setelah pemain yang diundang memenuhi syarat referral, kredit kontribusi referral diberikan hanya kepada pengundang. Pemain yang diundang tetap memperoleh kredit kontribusi guild quest dari aktivitasnya sendiri, tanpa kredit referral tambahan.
- Dasar: Pengguna memilih Pengundang saja pada pertanyaan penerima kredit referral.
- Dampak: Satu referral yang qualified menghasilkan satu pencatatan kredit referral. Catatan yang sama masuk agregat lifetime dan season yang sesuai, bukan diterbitkan dua kali. Kredit referral tidak menambah bobot kontribusi pada quest untuk pembagian bonus GQ-030/GQ-032.
- Batas keputusan: Kredit ini adalah kontribusi leaderboard. Hadiah referral berupa PP, GP, Scrip atau item belum ditetapkan; keputusan ini tidak menambah sumber Scrip di luar GQ-028.
- Terbuka: Besaran kredit, batas referral per pemain/guild, attribution jika ada beberapa undangan, minimum kontribusi untuk qualification, serta kondisi pengundang leave/kick sebelum target qualified.

### GQ-037: Satu kredit referral per pemain yang direkrut

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Satu UUID pemain yang direkrut hanya dapat menghasilkan satu kredit referral yang berhasil di seluruh server. Rejoin, pindah guild, disband, atau season baru tidak mengulang hak kredit tersebut. Referral pending yang invalid sebelum qualified belum menghabiskan jatah keberhasilan.
- Dasar: Pengguna memilih Sekali per pemain.
- Dampak: Sistem membutuhkan unique attribution pada UUID pemain yang direkrut dan status referral yang idempotent. Pemain baru tetap dapat berkontribusi normal setelahnya, tetapi tidak menghasilkan kredit referral kedua untuk pengundang lain.
- Terbuka: Besaran kredit, waktu pencatatan final, actor yang boleh melihat riwayat, dan penanganan koreksi admin.

### GQ-038: Referral qualified memberi kredit leaderboard dan Scrip

- Tanggal: 2026-11-07. Status: Disepakati pengguna; nominal dan batas budget masih terbuka.
- Keputusan: Setelah referral qualified, pengundang mendapat kredit leaderboard sesuai GQ-036 dan reward Scrip satu kali. Referral tidak memberi PP, GP, atau item langsung.
- Dasar: Pengguna memilih Kredit + Scrip.
- Dampak: GQ-028 diperluas. Sumber Scrip v1 adalah reward quest, admin grant, dan reward referral qualified. Shop NPC, shop pemain, penjualan item ke NPC, dan penjualan item ke pemain tetap ditunda ke update berikutnya. Reward referral harus atomic dan idempotent dengan status referral qualified/rewarded.
- Terbuka: Nominal Scrip tetap atau bertingkat, batas per guild/owner/season, budget referral, waktu pembayaran, koreksi admin, dan apakah Scrip referral ikut aturan transaksi yang sama dengan reward quest.

### GQ-039: Nominal reward referral tetap dari server

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Setiap referral yang qualified memberi nominal Scrip tetap yang ditentukan konfigurasi server. Pembayaran terjadi satu kali setelah qualification.
- Dasar: Pengguna memilih Nominal tetap server.
- Dampak: Reward referral dapat diprediksi dan diaudit, tidak bergantung pada nilai quest atau jumlah member. Nominal konfigurasi yang baru tidak mengubah reward referral yang sudah dibayar. Batas budget global/season dan permission perubahan konfigurasi masih terbuka.

### GQ-040: Guild tree unlock permanen dengan GP

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Owner membelanjakan GP untuk membuka node guild tree secara permanen. Member hanya dapat melihat node yang terbuka dan efeknya. Versi pertama tidak memiliki reset, refund, atau pemindahan node.
- Dasar: Pengguna memilih Unlock permanen dengan GP.
- Dampak: GP menjadi progression dan sink milik guild. Pembukaan node harus atomic, idempotent dan owner-only. Branch, prasyarat node, biaya, efek dan definisi “permanen” setelah disband masih perlu dirinci; tidak boleh ada uji-coba semua node melalui reset pada v1.

### GQ-041: Guild tree memberi efek ekonomi terukur

- Tanggal: 2026-11-07. Status: Disepakati pengguna; rincian node dan tax system masih terbuka.
- Keputusan: Efek guild tree v1 berfokus pada ekonomi yang dapat diukur, seperti modifier reward quest, biaya guild, akses kategori quest, atau modifier pajak. Semua efek divalidasi server dan tidak memberi bypass protection atau permission global.
- Dasar: Pengguna memilih efek ekonomi terukur dan menambahkan arah ekonomi dengan tax/pajak untuk lahan claim, guild dan sistem terkait.
- Dampak: Tax menjadi bagian dari arah ekonomi NusaCore yang perlu dirancang sebagai sistem tersendiri. Guild tree dapat menjadi salah satu tempat modifier pajak, tetapi tidak boleh mengubah tax menjadi nilai negatif atau menghapus kewajiban pajak tanpa keputusan ekonomi terpisah. Node harus memiliki cap dan dapat diaudit.
- Terbuka: Objek pajak, payer, penerima pembayaran, schedule, grace period, overdue consequence, tax sink, dan formula modifier.

### GQ-042: Tax lahan dan guild masuk scope v1

- Tanggal: 2026-11-07. Status: Disepakati pengguna; payer dan aturan pemungutan masih terbuka.
- Keputusan: Tax lahan untuk claim dan tax guild masuk scope implementasi v1 bersama guild dan quest. Tax bukan hanya extension point untuk update berikutnya.
- Dasar: Pengguna memilih Tax lahan + guild di v1.
- Dampak: Currency, guild, claim, tax scheduler, transaction ledger, overdue state dan UI tax perlu dirancang sebagai satu batas sistem. Tax collection tetap server-authoritative, atomic dan tidak boleh melakukan disk I/O pada tick thread. Guild tree dapat memodifikasi tax hanya melalui aturan server yang dibatasi.
- Terbuka: payer masing-masing tax, penerima pembayaran, jadwal, grace period, overdue consequence, tax sink, formula, caps, dan cara menangani claim/guild yang dibuat atau dibubarkan di tengah periode.

### GQ-043: Pajak dibayar pemilik masing-masing dari wallet pribadi

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Pemilik claim membayar pajak lahannya dari wallet Scrip pribadi. Owner guild membayar pajak guild dari wallet Scrip pribadinya. Kas bersama guild tidak ditambahkan oleh keputusan ini.
- Dasar: Pengguna memilih Owner claim + Owner guild pada pertanyaan payer tax v1.
- Dampak: Pemain yang memiliki claim sekaligus menjadi Owner guild memiliki dua kewajiban terpisah. Member tidak otomatis ikut membayar pajak guild, dan Owner guild tidak otomatis membayar pajak claim milik Member. Pembayaran tetap mengikuti aturan wallet tanpa saldo negatif dari GQ-026.
- Batas keputusan: Pilihan ini menetapkan pihak pembayar dan sumber saldo, bukan persetujuan autodebit atau pemungutan saat offline.
- Terbuka: Cara pembayaran, jadwal, nominal, grace period, tunggakan, penerima pembayaran, pajak claim administrator, hubungan pajak dengan satu claim gratis, serta penanggung tagihan ketika ownership berubah.

### GQ-044: Claim gratis dibuat, tetap dikenai pajak berkala

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Membuat satu claim pemain tetap gratis. Selama dimiliki, claim tersebut dikenai pajak berkala yang dibayar pemiliknya dari wallet Scrip pribadi sesuai GQ-043. Batas satu claim pemain secara global tetap berlaku.
- Dasar: Pengguna memilih Gratis buat, kena pajak saat menyelaraskan aturan claim gratis dengan pajak v1.
- Dampak: Gratis berarti tanpa biaya pembuatan, bukan bebas biaya pemeliharaan. Nominal dan tagihan pertama perlu diseimbangkan dengan penghasilan quest karena saldo awal pemain adalah 0. Sistem claim saat ini belum memungut pajak; GQ-044 adalah spesifikasi untuk implementasi mendatang.
- Terbuka: Nominal, interval, tagihan pertama, masa tenggang, konsekuensi tunggakan, pajak claim administrator, migrasi claim lama, serta perlakuan unclaim/reclaim agar tidak dipakai untuk mengulang periode bebas tagihan.

### GQ-045: Pembayaran pajak manual dengan autodebit opsional

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Pembayaran pajak claim dan guild default manual melalui menu atau command. Pemilik dapat mengaktifkan autodebit secara terpisah untuk claim dan guild. Saat autodebit aktif, server membayar tagihan pada jatuh tempo jika saldo wallet pemilik mencukupi.
- Dasar: Pengguna memilih Manual + autodebit.
- Dampak: Jumlah tagihan, jatuh tempo, status pembayaran, dan status autodebit harus terlihat di menu. Jika saldo kurang, tagihan tetap belum lunas dan saldo tidak menjadi negatif. Pembayaran manual dan autodebit harus menyelesaikan tagihan yang sama secara atomic dan idempotent agar tidak terjadi pembayaran ganda.
- Batas keputusan: GQ-045 melengkapi pilihan payer pada GQ-043. Jadwal, pemungutan saat offline, percobaan ulang setelah saldo kurang, prioritas jika dua tagihan memakai wallet yang sama, dan pengaturan autodebit setelah transfer ownership belum ditentukan.

### GQ-046: Tagihan berjalan saat offline dan claim menunggak disuspend

- Tanggal: 2026-11-07. Status: Disepakati pengguna; batas akses dan waktu mulai tunggakan perlu dirinci.
- Keputusan: Tagihan pajak tetap berjalan ketika pemilik offline. Claim yang sudah menunggak menjadi suspended, dengan akses dibatasi hanya untuk admin yang berwenang.
- Dasar: Pengguna menetapkan tagihan tetap berjalan dan claim menunggak disuspend dengan akses hanya admin.
- Dampak: Kepemilikan dan trust biasa tidak memberi pengecualian terhadap pembatasan claim suspended. Hak admin harus diperiksa server melalui permission default-deny sesuai fondasi proyek. Suspend bukan pelepasan claim menjadi wilderness atau pemindahan kepemilikan kepada admin.
- Batas keputusan: Tagihan berjalan saat pemain offline tidak otomatis menetapkan autodebit saat offline, perlakuan waktu server mati, atau sanksi untuk guild menunggak.
- Terbuka: Arti akses (interaksi saja atau termasuk masuk area), node admin yang berwenang, awal status menunggak dan masa tenggang, cara pemulihan setelah pembayaran, penagihan selama suspended, otomasi/world effects, serta unclaim/reclaim ketika memiliki tunggakan.

### GQ-047: Claim suspended mengunci interaksi, tetap boleh dilalui

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Pada claim suspended, semua non-admin, termasuk pemilik, trusted player, dan pengunjung, tidak dapat build (memasang/menghancurkan blok), membuka container, atau use (memakai tombol dan objek interaktif). Pemain tetap boleh masuk dan berjalan melewati area. Hanya admin berizin yang dapat berinteraksi.
- Dasar: Pengguna memilih Kunci interaksi saat memperjelas akses claim suspended di GQ-046.
- Dampak: Suspension tidak memerlukan pengusiran atau teleport otomatis ketika pemain masuk, login, atau respawn di area tersebut. Jalur melihat tagihan dan membayar melalui menu/command tetap tersedia bagi pemilik sesuai permission. Claim tidak menjadi wilderness; status suspended menahan izin interaksi biasa.
- Batas keputusan: GQ-047 menetapkan interaksi pemain dan kebebasan bergerak. Node admin yang berwenang, pemulihan setelah pembayaran, otomasi (misalnya hopper/piston), dan efek dunia tetap perlu dirinci.

### GQ-048: Claim pulih otomatis setelah tunggakan pajak lunas

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Suspension karena pajak dibuka otomatis setelah seluruh tunggakan pajak claim lunas dan pembayaran berhasil disimpan. Izin pemilik dan trusted player kembali mengikuti pengaturan yang berlaku. Tagihan yang belum jatuh tempo tidak wajib dibayar untuk pemulihan.
- Dasar: Pengguna memilih Otomatis setelah lunas pada pertanyaan pemulihan claim.
- Dampak: Pemulihan tidak menunggu admin online. Claim tidak boleh terlihat aktif sebelum pelunasan tercatat; retry atau restart harus tetap menghasilkan satu pembayaran dan pemulihan yang konsisten.
- Batas keputusan: Pemulihan ini khusus suspension pajak. Pembatasan administratif lain tidak otomatis dicabut. Pembayaran sebagian belum memulihkan claim selama masih ada tunggakan.
- Terbuka: Definisi awal tunggakan, urutan pembayaran beberapa tagihan, dukungan cicilan, akumulasi pajak selama suspended, dan status tagihan saat unclaim.

### GQ-049: Autodebit tetap berjalan saat pemilik offline

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Autodebit claim atau guild yang sudah diaktifkan tetap dicoba saat pemilik offline. Server membayar invoice jatuh tempo dari wallet jika saldo cukup. Default autodebit tetap mati sesuai GQ-045.
- Dasar: Pengguna memilih Tetap saat offline.
- Dampak: Pemilik dapat menjaga claim/guild tetap lunas tanpa login, tetapi Scrip dapat berkurang saat offline. Setiap pembayaran otomatis harus masuk transaction ledger dan riwayat tagihan. Jika saldo kurang, invoice tidak lunas dan mengikuti aturan tunggakan/suspension.
- Batas keputusan: GQ-049 berlaku untuk invoice yang jatuh tempo ketika server berjalan. Perlakuan server mati, urutan beberapa invoice, dan perubahan pengaturan autodebit setelah transfer ownership masih terbuka.

### GQ-050: Invoice, grace period, lalu suspended

- Tanggal: 2026-11-07. Status: Disepakati pengguna; durasi grace period masih menjadi konfigurasi terbuka.
- Keputusan: Jatuh tempo membuat invoice berstatus `past_due`. Selama grace period claim tetap aktif. Setelah grace period habis tanpa pelunasan penuh, claim menjadi suspended. Pembayaran sebagian mengurangi saldo invoice, tetapi tidak memulihkan claim sampai seluruh tunggakan lunas.
- Dasar: Pengguna memilih Invoice + grace + suspend.
- Dampak: Tax system membutuhkan state transition yang terlihat di UI dan tersimpan dalam ledger. GQ-047 berlaku setelah suspension. GQ-048 memulihkan claim setelah saldo seluruh invoice yang menunggak menjadi lunas. Grace period berlaku untuk tax claim dan tax guild secara terpisah, kecuali aturan konfigurasi menyatakan lain.
- Terbuka: Durasi grace, nominal/interval, apakah denda/late fee ada, apakah invoice baru dibuat selama `past_due`/suspended, urutan pelunasan, dan konsekuensi tax guild `past_due`/suspended.

### GQ-051: Siklus pajak tetap 30 hari

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Pajak claim dan guild memakai periode tetap 30 hari per objek. Siklus ditentukan dari tanggal objek dibuat atau invoice pertama, bukan tanggal kalender bersama.
- Dasar: Pengguna memilih Periode tetap 30 hari.
- Dampak: Invoice tidak jatuh serentak hanya karena bulan kalender dan tidak membutuhkan timezone untuk menentukan tanggal tagihan. Server menyimpan batas siklus/invoice secara eksplisit. Nominal pajak, grace period, dan perlakuan perubahan waktu server masih perlu dirinci.

### GQ-052: Pajak menjadi tax sink

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Scrip yang dibayar untuk tax claim dan tax guild menjadi tax sink. Scrip dikeluarkan dari peredaran setelah pembayaran berhasil; pembayaran tidak masuk ke wallet treasury, wallet guild, atau wallet claim.
- Dasar: Pengguna memilih Tax sink.
- Dampak: Pajak mengurangi suplai Scrip tanpa membuat saldo tersembunyi. Transaction ledger tetap mencatat payer, invoice, amount, waktu, dan sink reason agar pembayaran bisa diaudit. Treasury server dan kas guild tidak menjadi bagian v1 dari keputusan ini.
- Terbuka: Nilai pajak, kebijakan perubahan nominal, tampilan sink pada riwayat, pembatalan/refund pembayaran salah, dan apakah denda/late fee juga menjadi sink.

### GQ-053: Tunggakan tax guild tidak men-suspend guild

- Tanggal: 2026-11-07. Status: Disepakati pengguna; debt dan late fee masih terbuka.
- Keputusan: Tax guild yang melewati grace period tidak membuat guild suspended. Guild tetap dapat dibuka dan digunakan; data anggota, About, leaderboard, quest guild, invite, transfer ownership, dan guild tree tetap tersedia sesuai permission. Invoice tetap tercatat sebagai belum lunas.
- Dasar: Pengguna memilih Tidak ada suspend guild.
- Dampak: Enforcement tax guild berbeda dari claim suspended pada GQ-046/GQ-047. Tunggakan tidak menghapus progres atau membubarkan guild. Sistem tetap harus menampilkan status overdue dengan jelas agar Owner mengetahui kewajibannya.
- Terbuka: Apakah debt menumpuk tanpa batas, apakah late fee ada, apakah fitur tertentu tetap memiliki batas ekonomi, dan cara pemulihan invoice lama.

### GQ-054: Tunggakan guild hanya menumpuk sebagai pokok

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Tax guild baru tetap terbit setiap 30 hari. Invoice yang melewati grace period menambah pokok yang harus dibayar, tanpa bunga atau denda tambahan. Pembayaran sebagian mengurangi sisa pokok invoice.
- Dasar: Pengguna memilih Pokok saja.
- Dampak: Debt guild dapat bertambah dari invoice pokok, tetapi tidak berbunga. Scrip tetap menjadi tax sink hanya ketika pembayaran berhasil. Status invoice, total pokok tertunggak, dan riwayat pembayaran harus terlihat oleh Owner.
- Terbuka: Batas debt, urutan pelunasan beberapa invoice, debt saat ownership transfer/disband, dan perlakuan server mati.

### GQ-055: Debt tax guild ikut guild saat transfer ownership

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Debt tax guild tetap melekat pada guild. Transfer ownership menampilkan total pokok tertunggak sebelum konfirmasi; setelah transfer, Owner baru menjadi payer berikutnya dan menanggung debt guild. Wallet Owner lama tidak otomatis dipotong.
- Dasar: Pengguna memilih Debt ikut guild, Owner baru menanggung.
- Dampak: Transfer ownership harus membawa snapshot debt dan menjadi operasi atomic. UI tidak boleh menyembunyikan tunggakan dari target. Debt bukan personal debt Owner lama, dan tidak menghambat transfer secara otomatis.
- Terbuka: Urutan pembayaran invoice setelah transfer, autodebit setting, debt saat disband, serta apakah debt claim pernah mengikuti ownership claim dengan aturan yang sama.

### GQ-056: Baseline rencana v1 disetujui

- Tanggal: 2026-11-07. Status: Disepakati pengguna.
- Keputusan: Dokumen ini dan urutan implementasi v1 menjadi baseline untuk pekerjaan coding guild/quest. Fase pertama dimulai dari Currency + Scrip ledger. Parameter yang masih terbuka tetap menjadi gate sebelum fase terkait dan tidak boleh diisi diam-diam.
- Dasar: Pengguna menyetujui baseline dan urutan implementasi v1.
- Dampak: Implementasi sekarang dibatasi pada wallet integer, transaction ledger dan kontrak currency yang diperlukan fase berikutnya. Guild core, tax engine, quest engine, tree dan menu baru masuk setelah dependensi masing-masing siap.

### GQ-057: Tarif tax claim mengikuti jarak dari world spawn

- Tanggal: 2026-11-10. Status: Disepakati pengguna.
- Keputusan: Tax claim v1 mengikuti jarak claim dari world spawn; server menetapkan tariff dan maximum cap. Pembuatan awal satu claim pemain tetap gratis sesuai GQ-044.
- Dasar: Pengguna memilih opsi “Ikuti jarak (Recommended)” ketika ditanya apakah pajak claim mengikuti jarak dari spawn atau flat.
- Dampak: Kebijakan jarak yang sebelumnya hanya aspirasi blueprint kini diselaraskan sebagai arah tax claim. Ini belum berarti tax collection atau paid land purchase telah diimplementasikan.
- Terbuka: nilai rate/cap, definisi metrik dan formula jarak, perlakuan lintas dimensi, perubahan `/setworldspawn`, waktu tagihan pertama/grace, dan apakah paid land purchase akan ada. Tidak ada formula atau nilai yang diasumsikan oleh keputusan ini.

### GQ-058: Invoice tax pertama jatuh tempo setelah 30 hari

- Tanggal: 2026-11-10. Status: Disepakati pengguna.
- Keputusan: Tanggal pembuatan claim/guild menjadi anchor siklus; invoice tax pertama jatuh tempo setelah satu periode penuh 30 hari. Ini tidak mencakup atau menggantikan harga pembelian guild di muka.
- Dasar: Pengguna memilih opsi “Hari ke-30 (Recommended)” untuk waktu jatuh tempo tax pertama bagi claim/guild baru.
- Dampak: Estimasi tagihan dapat ditampilkan sejak awal dan pembayaran dapat dilakukan sebelum jatuh tempo setelah fitur tersedia; nilai harga/rate belum final.
- Terbuka: Perlakuan objek lama saat migrasi/aktivasi, waktu server mati dan koreksi jam, reclaim, serta nilai tarif tetap memerlukan keputusan terpisah. Grace period ditetapkan tiga hari oleh GQ-059.

### GQ-059: Grace period invoice tax adalah tiga hari

- Tanggal: 2026-11-10. Status: Disepakati pengguna.
- Keputusan: Grace period claim dan guild adalah tiga hari setelah tanggal jatuh tempo. Untuk claim baru, due pada hari ke-30 (GQ-058) dan grace berakhir pada hari ke-33. Partial payment tidak mereset atau memperpanjang grace.
- Dasar: Pengguna memilih “3 hari” dari opsi durasi grace.
- Dampak: Sesuai GQ-047/050, hanya claim dengan tunggakan yang tersisa setelah grace berakhir menjadi suspended; guild tetap dapat digunakan saat overdue sesuai GQ-053.
- Terbuka: Perlakuan clock/server downtime, nilai tariff/rate/cap dan migrasi claim/guild lama.

### GQ-060: Auction tidak memiliki biaya

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Auction tidak dikenakan ongkos apa pun — tidak ada biaya listing, biaya penjualan, biaya pembatalan, maupun potongan saat penarikan. Tidak ada alasan ledger `AUCTION_*` untuk biaya.
- Dasar: Pengguna: "ngilangin ongkos auction".
- Dampak: Auction hanya memindahkan Scrip antar pemain dan memindahkan item; ia bukan tax sink dan bukan sumber Scrip baru. Ini menggantikan asumsi lama bahwa auction punya fee.
- Terbuka: batas jumlah listing, durasi listing, dan penanganan item yang tidak terjual atau kedaluwarsa.

### GQ-061: Cakupan tax v1 adalah aset, perusahaan, clan, dan transportasi

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Tax v1 hanya terdiri dari empat jenis: (a) tax aset — claim/rumah, (b) tax perusahaan — tambang/toko, (c) tax clan, dan (d) tax transportasi. Tidak ada tax auction (GQ-060) dan tidak ada tax per transaksi.
- Dasar: Pengguna: "sekarang tax cuman di antara asset (claim rumah), pajak perusahaan (such as bikin tambang/toko), trus pajak clan".
- Dampak: Daftar ini menjadi batas lingkup. Sebuah fitur baru tidak otomatis menjadi objek tax hanya karena ia menghasilkan uang.

### GQ-062: Tax perusahaan ditunda

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Tax perusahaan (tambang/toko) belum diimplementasikan. Statusnya "coming soon".
- Dasar: Pengguna: "pajak perusahaan, nanti dulu coming soon".
- Terbuka: definisi "perusahaan" itu sendiri — entitas apa yang dihitung, bagaimana didaftarkan, siapa pemiliknya, dan apakah tambang dan toko diperlakukan sama.

### GQ-063: Tax clan hanya dibebankan kepada owner

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Tax clan dibebankan hanya kepada owner guild dan dibayar dari wallet pribadi owner. Anggota tidak menanggung bagian apa pun.
- Dasar: Pengguna: "pajak clan (ini hanya berlaku ke owner)". Sejalan dengan GQ-043 yang sudah menetapkan pembayaran dari wallet pribadi pemilik.
- Dampak: Konsisten dengan GQ-055 — debt ikut guild saat ownership transfer, dan owner baru menjadi pembayar berikutnya.
- Terbuka: dasar pengenaan (flat per guild, atau mengikuti jumlah anggota/GP), siklus tagihan, dan apakah tax clan menggantikan atau menambah harga pembuatan guild yang sudah ada di GQ-025.

### GQ-064: Harga jual bulk turun khusus untuk pemain yang menjual

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Ketika seorang pemain menjual barang dalam jumlah besar, harga barang tersebut turun hanya untuk pemain itu. Pemain lain tidak terpengaruh. Efeknya per pasangan (pemain, item), bukan harga global.
- Dasar: Pengguna: "kalo semisal player menjual barang secara bulk, harga barang tersebut akan turun spesifik hanya untuk player itu saja".
- Dampak: Memperluas GQ-028. Menjual ke NPC/shop menjadi sumber Scrip baru, dan harga tidak lagi konstanta global per item. Supply/demand menjadi per pemain, sehingga satu pemain tidak bisa merusak harga pemain lain — tetapi juga berarti pasar tidak pernah benar-benar "jenuh" secara server.
- Terbuka: besar penurunan per unit, apakah harga pulih terhadap waktu dan seberapa cepat, batas bawah harga, apakah efek bertahan setelah restart, dan apakah membeli kembali ikut menaikkan harga.

### GQ-065: Tax aset mengikuti jarak dari lobby/maincity (amandemen GQ-057)

- Tanggal: 2026-11-23. Status: Disepakati pengguna; nilai angka masuk konfigurasi.
- Keputusan: Titik acuan tax aset adalah koordinat maincity, yaitu titik yang dipakai `/lobby` dan diatur oleh `/setlobby`. GQ-057 menyebut "world spawn"; pada implementasi sekarang keduanya adalah titik yang sama, dan keputusan ini menegaskan bahwa yang dimaksud adalah lobby.
- Skala: 1 blok = 1 meter. Pita yang disebut pengguna: 100 m, 200 m, dan 1000 m.
- Arah kurva: **makin jauh makin murah**, dan itu disengaja. Alasan pengguna: pemain yang mencari tanah murah akan tinggal jauh dari trading center, sehingga perjalanan ke pusat dagang memakan waktu dan gameplay menjadi lebih panjang. Ini menjawab kekhawatiran sebelumnya dengan arah sebaliknya: maincity memang bukan tempat tinggal, melainkan pusat layanan dan perdagangan.
- Bentuk kurva: dikonfirmasi pengguna pada 2026-11-23 sebagai **pola cincin**. Dari 0-100 m harga tertinggi, turun sampai 1 km, datar di titik terendah antara 1 km dan 2-3 km, lalu naik lagi dan sangat mahal di atas 2-3 km (GQ-068). Inti mahal, sabuk murah menjadi tempat tinggal, frontier menghukum.
- Terbuka: nilai harga dasar, harga minimum, harga frontier, dan batas 2 atau 3 km yang dipilih — semuanya masuk konfigurasi server, bukan angka tetap di kode. Juga: bentuk interpolasi (linear atau kurva), metrik jarak (horizontal saja atau 3D), lintas dimensi (Nether/End), dan perilaku saat `/setlobby` dipindahkan.

### GQ-066: Tax transportasi memakai harga tetap

- Tanggal: 2026-11-23. Status: Arah disepakati, mekanisme belum.
- Keputusan: Tax transportasi (misalnya kuda) memakai nominal tetap. Ia tidak mengikuti jarak dan tidak mengikuti nilai aset.
- Dasar: Pengguna: "pajak transportasi kayak kuda dibikin fixed aja harga nya".
- Terbuka: mekanismenya belum ditetapkan; pengguna menyatakan belum tahu cara kerjanya. Kandidat yang diajukan: (a) biaya registrasi sekali saat hewan dijadikan milik terdaftar, (b) biaya kandang berulang per hewan, (c) tarif per penggunaan stable/teleport. Rekomendasi: (a) — satu kali, paling sedikit kode, tidak butuh siklus tagihan maupun penagihan offline.

### GQ-067: Easy NPC diusulkan sebagai basis NPC (BELUM disepakati)
- Tanggal: 2026-11-23. Status: Usulan, bukan keputusan.
- Fakta yang diverifikasi: Easy NPC (repo `MarkusBordihn/BOs-Easy-NPC`, lisensi MIT) tersedia untuk Fabric 1.21.1; versi terakhir 7.21.0 dirilis 2026-11-22. Mod ini butuh terpasang di sisi server dan sisi client. Fiturnya mencakup NPC dengan dialog, trading, dan interaksi.
- Catatan integrasi: trading bawaan Easy NPC tidak mengetahui Scrip, jadi logika shop, harga per-pemain (GQ-064), dan pencatatan ledger tetap harus berada di NusaCore. Yang dibutuhkan dari Easy NPC adalah entity-nya dan hook interaksi — klik kanan NPC membuka menu NusaCore. Hook ini belum diverifikasi.
- Alternatif: NPC vanilla (villager atau armor stand) tanpa dependensi baru, tetapi tampilan terbatas; atau entity NPC sendiri di dalam NusaCore dengan kontrol penuh tetapi kerja lebih besar.
- Terbuka: pilihan mod, dan apakah hook interaksi Easy NPC cukup untuk membuka menu NusaCore.

### GQ-068: Claim di luar 1 km tetap boleh, dengan zona frontier yang sangat mahal

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Claim boleh dibuat di luar 1 km. Harga tetap di titik terendah mulai 1 km sampai 2-3 km, lalu setelah 2-3 km harga naik lagi dan sangat mahal.
- Dasar: Pengguna: "boleh tpi lebih mahal lagi mungkin kita mentokin sampe 2 - 3 kilo lah ya baru mahal lagi, mahal nya mahal bgt".
- Dampak: Bentuk akhirnya adalah pola cincin, bukan lereng tunggal. Inti 0-100 m mahal, sabuk 1-2.5 km paling murah dan menjadi tempat tinggal utama, frontier di atas 2.5 km menghukum. Sabuk murah inilah yang menghasilkan perjalanan panjang ke trading center yang diminta GQ-065.
- Terbuka: pilihan 2 km atau 3 km untuk batas frontier, besaran harga frontier, dan apakah harga frontier tumbuh lagi tanpa batas setelahnya.

### GQ-069: Tax clan adalah biaya berulang di atas harga pembuatan guild

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Harga pembuatan guild (GQ-025) tetap ada sebagai biaya sekali bayar. Tax clan adalah biaya berulang yang terpisah, dibebankan hanya ke owner dan dibayar dari wallet pribadi owner (GQ-063).
- Dasar: Pengguna memilih "Tambahan berulang".
- Dampak: Guild punya dua beban biaya dengan sifat berbeda — satu di depan saat dibuat, satu berkala selama berdiri. Sesuai GQ-053, tunggakan tax clan tidak men-suspend guild; pokoknya menumpuk dan ikut guild saat ownership transfer (GQ-055).
- Terbuka: nominal tax, siklus tagihan (disarankan 30 hari agar sama dengan claim), dan apakah owner yang tidak mampu membayar kehilangan hak apa pun selain menumpuk pokok.

### GQ-070: Harga bulk pulih perlahan terhadap waktu

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Penurunan harga akibat penjualan bulk (GQ-064) bersifat sementara dan pulih perlahan seiring waktu nyata sampai kembali ke harga normal.
- Dasar: Pengguna memilih "Pulih perlahan seiring waktu".
- Dampak: Pemain tidak dihukum permanen karena sekali menjual banyak, tetapi menjual bertubi-tubi tetap tidak menguntungkan.
- Terbuka: laju pemulihan, batas bawah harga, apakah pemulihan berjalan saat pemain offline, dan apakah laju pemulihan sama untuk semua item.

### GQ-071: Transport tax adalah lisensi sekali bayar (DIGANTIKAN GQ-072)

> Status: dibatalkan. Lihat GQ-072. Lisensi sekali bayar butuh sistem kepemilikan kedua di atas icys-better-horses, dan tidak punya tuas penegakan.

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Transport diwujudkan sebagai **lisensi sekali bayar per hewan**, bukan tagihan berulang. Membayar sekali membuat hewan itu milik pemain: pemain lain tidak bisa membunuh atau menaikinya, di mana pun hewan itu berada. Tidak ada refund saat dilepas, dan tidak ada tagihan saat hewan mati.
- Dasar: Pengguna memilih opsi ini dari tiga mekanisme yang diajukan (lisensi sekali, kandang berkala, tarif per pakai) setelah melihat perbandingannya.
- Alasan utama: kuda mati atau hilang adalah hal biasa. Tagihan berulang untuk hewan yang sudah tidak ada adalah sumber bug, bukan sumber pemasukan. Lisensi sekali juga tidak butuh semantik suspend seperti claim, karena tuas penegakannya adalah proteksi itu sendiri.
- Mekanisme penegakan: lisensi adalah produknya. Hewan tanpa lisensi berperilaku vanilla; hewan berlisensi hanya boleh disentuh pemiliknya (dan staf dengan `nusacore.admin.bypass`).
- Batas yang dinyatakan: hewan tetap bisa mati karena jatuh, lava, atau mob. Membuatnya kebal akan mengubah peliharaan menjadi objek abadi dan membuat jalur rilis-saat-mati tidak bermakna. Konsekuensinya, griefer masih bisa menggiring mob ke hewan berlisensi — ini residual vector slice ini.
- Konfigurasi: `config/nusacore-transport.json` berisi `licensePrice` (wajib) dan `maxPerPlayer` (opsional, 0 berarti tanpa batas). Tidak ada nilai default.
- Terbuka: transfer lisensi antar pemain, perahu dan minecart, proteksi dari damage mob, dan stable/ferry yang akan memungkinkan tarif per pakai.

### GQ-072: Transport dibebankan sebagai biaya revival, bukan lisensi atau pajak berkala

- Tanggal: 2026-11-23. Status: Disepakati pengguna. Menggantikan GQ-071.
- Dasar pembatalan GQ-071: setelah jar `icys-better-horses` diperiksa, seluruh siklus hidup kuda ternyata sudah dimiliki mod itu — klaim dan bonding, `horse_exclusivity` untuk riding, layar roster, whistle, summon, dan revival. Sistem kepemilikan kedua di atasnya adalah duplikasi, bukan fitur; dua mod yang sama-sama memutuskan siapa boleh menaiki kuda adalah cara mendapatkan bug yang tidak bisa direproduksi.
- Keputusan: transport hanya dibebankan pada satu momen, yaitu menghidupkan kuda yang mati. `revivalPrice` diambil dari `config/nusacore-revival.json`, tanpa nilai default.
- Alasan pajak berkala ditolak: NusaCore tidak memiliki tuas penegakan. Riding, whistle, dan summon semuanya milik mod lain, jadi tagihan yang tidak dibayar tidak berakibat apa pun — itu donasi, bukan pajak.
- Alasan revival dipilih: ini satu-satunya peristiwa transport yang berulang secara alami, dan pemain memang sudah membayar untuk itu (mod menagih 10 XP level dan 20 bond). Menagih Scrip di momen yang sama adalah sink yang tidak butuh siklus tagihan, aturan suspend, maupun akuntansi untuk hewan yang sudah tidak ada.
- Mekanisme: `HorseManagementMixin` menjaga `HorseManagement.revive`. HEAD menolak revival bila wallet tidak cukup, sebelum apa pun di-spawn. RETURN menagih hanya bila panggilan mod itu melaporkan sukses, sehingga Scrip tidak pernah diambil untuk revival yang gagal dengan sendirinya.
- Ketahanan: target disebut sebagai string, setiap injeksi memakai `require = 0`, dan config mixin-nya `required: false`. Bila mod itu berubah bentuk atau tidak terpasang, Mixin mencatat warning dan NusaCore tidak menagih; server tetap start. Terverifikasi saat boot tanpa mod: warning target tidak ditemukan, lalu `Done (4.424s)`.
- Arah gagal-aman: fee dilewati bila harga belum di-set, currency storage belum siap, atau pemain memegang `nusacore.revival.exempt`. Ini kebalikan dari aturan claim, dan disengaja: claim yang tersuspend hanya merepotkan, sedangkan kuda yang tidak bisa dihidupkan karena database tersendat adalah kehilangan properti.
- Terbuka: cap kuda per pemain (mod tidak punya batas, dan menghitung kuda butuh membaca roster-nya), serta biaya transport lain selain revival.

### GQ-073: Cap 2 kuda per pemain, dihitung dari roster mod kuda

- Tanggal: 2026-11-23. Status: Disepakati pengguna. Melengkapi GQ-072.
- Keputusan: satu pemain maksimal memiliki sejumlah kuda tetap (config), dengan angka yang disepakati 2. Tidak ada sistem kepemilikan kedua; cap hanya membaca dan menolak, pemiliknya tetap `icys-better-horses`.
- Alasan cap ada: mod kuda yang terpasang tidak punya batas, dan tanpa batas seorang pemain bisa menaklukkan semua kuda di jangkauan lalu membuatnya tidak bisa diganggu pemain lain — kegagalan yang sama dengan claim tanpa batas ukuran.
- Sumber hitungan: `HorseManagement.buildRoster(ServerPlayer)` milik mod kuda, bukan tabel NusaCore. Daftar itu sama dengan yang ditampilkan layar roster, jadi cap tidak bisa berbeda dari yang dilihat pemain.
- Kuda mati dan anak kuda tetap dihitung (pilihan pengguna). Alasan kuda mati dihitung: kalau tidak, pemain yang kehilangan kuda bisa menaklukkan pengganti tanpa pernah membayar biaya revival, sehingga fee menjadi opsional. Konsekuensinya dinyatakan: pemain dengan dua kuda mati harus menghidupkan atau melepas satu sebelum menaklukkan yang baru.
- Penegakan taming: `HorseTamingMixin` membatalkan di HEAD `AbstractHorse.tameWithName`, sebelum flag tamed dan owner ditulis, sehingga kuda tetap liar dan bisa ditaklukkan lagi nanti. Sengaja **bukan** di `setOwnerUUID`: membatalkan di sana meninggalkan kuda berstatus tamed tanpa owner, keadaan yang tidak bisa dipulihkan pemain. Prioritas mixin 1500 menempatkannya setelah injeksi creative-taming mod kuda, jadi mode creative tidak menembus cap.
- Penegakan breeding: `AnimalBreedingMixin` membatalkan di HEAD `Animal.spawnChildFromBreeding`, sebelum foal ada, lalu mereset love kedua induk agar tidak mengulang tiap tick. Yang diperiksa adalah setiap pemain yang jumlahnya akan bertambah: love cause kedua induk, dan owner kedua induk lewat `bh_getOwner`. Owner yang offline dilewati, bukan ditebak.
- Arah gagal-aman: tanpa angka di config, roster tidak terbaca, atau pemain memegang `nusacore.horse.exempt`, aksi lolos. Log startup menyebut mana yang terjadi.
- Terbuka: kuda milik pemain offline yang dibiakkan orang lain (owner tidak ada untuk diberi tahu), serta stable atau mekanisme kuda bersama.

### GQ-074: Parameter harga bulk

- Tanggal: 2026-11-23. Status: Disepakati pengguna. Melengkapi GQ-064 dan GQ-070; belum ada implementasi.
- Keputusan: ambang bulk **16 unit** item yang sama per pemain. Di atas ambang itu harga untuk penjual tersebut turun **2% per unit**. Harga tidak pernah turun di bawah **40%** harga normal. Pemulihan **1% per jam** waktu nyata, dihitung sejak penjualan bulk terakhir item itu.
- Alasan: 16 unit adalah jumlah satu stack setengah; di bawah itu penjualan masih terasa "manual". Turun 2% per unit berarti stack penuh (64) jatuh ke ~52% harga normal, dan dua stack menyentuh lantai 40% - cukup terasa tanpa membuat menjual sama sekali tidak berguna.
- Pemulihan 1%/jam berarti penurunan penuh dari lantai kembali normal dalam sekitar 30 jam nyata. Itu membuat penjualan besar tetap punya biaya, tanpa menghukum pemain permanen (GQ-070).
- Cakupan: hanya penjual itu, hanya item itu (GQ-064). Pemain lain di pasar yang sama tidak terpengaruh, dan item lain tidak ikut turun.
- Masuk config: `bulkThreshold`, `bulkDropPercentPerUnit`, `bulkFloorPercent`, `bulkRecoveryPercentPerHour`.
- Terbuka: apakah pemulihan dihitung dari penjualan terakhir atau berjalan terus walau pemain tidak menjual lagi (usulan: terus berjalan dari penjualan terakhir).

### GQ-075: Angka ekonomi yang dipakai server

- Tanggal: 2026-11-23. Status: Disepakati pengguna, satu paket.
- Semua angka di bawah masuk config masing-masing dan tetap tanpa default di kode; yang berubah hanya nilai yang dipakai server ini.
- Pajak aset: inti (0-100 m) **1000**, sabuk (1 km sampai frontier) **200**, frontier **5000**, batas frontier **3 km**, siklus 30 hari, grace 3 hari (GQ-051, GQ-058, GQ-059). Batas 3 km dipilih dari dua opsi GQ-065 supaya peta punya ruang tinggal lebih luas sebelum zona mahal.
- Pajak clan: **300** per siklus 30 hari, dibayar owner saja (GQ-063, GQ-069).
- Guild: buat **2500** sekali bayar, ganti nama **500**, ganti deskripsi **250**, refund bubar **50%** dari harga yang benar-benar dibayar, kapasitas anggota **20** (GQ-014, GQ-017, GQ-024, GQ-025).
- Kuda: biaya revival **150** per revival (GQ-072), cap **2** kuda (GQ-073).
- Acuan skala yang dipakai saat memilih angka: 1 Scrip kira-kira 1 menit bermain normal, sekitar 300 Scrip per jam dari quest dan menjual barang. Pajak aset inti kira-kira 3 jam kerja per 30 hari, sabuk kira-kira 30 menit, frontier kira-kira 14 jam.
- Catatan: `nusacore-transport.json` (lisensi transportasi) sudah tidak dibaca kode mana pun sejak GQ-072 menggantikan GQ-071. File itu sisa dan boleh dihapus dari direktori server.

### GQ-076: Auction punya aturan anti-spam, parameternya ditunda

- Tanggal: 2026-11-23. Status: Disepakati pengguna (arahnya); angka belum.
- Keputusan: Auction **akan** punya pembatas supaya orang tidak sembarangan membanjiri pasar. Karena auction ditunda (GQ-060 tetap tanpa biaya), pembatas ini dicatat dan baru dirancang saat lane auction dikerjakan.
- Dasar: Pengguna: "bisa kita tambahkan tuh biar orang ga sembarangan, catat aja dulu sampai auction siap untuk di develop."
- Bentuk yang mungkin, belum dipilih: batas jumlah listing aktif per pemain, batas per item, durasi listing, jeda antar listing. Tidak ada biaya listing (GQ-060), jadi pembatasnya bersifat kuantitatif, bukan finansial.
- Terbuka: semua angka dan bentuknya; juga apakah batasnya per pemain atau per akun/guild.

### GQ-077: Transfer Scrip lewat command, dan juga tersedia di GUI

- Tanggal: 2026-11-23. Status: Disepakati pengguna (bentuknya); detail belum.
- Keputusan: Pemain dapat mengirim Scrip ke pemain lain lewat command, dan aksi yang sama juga ada di GUI. Ini prasyarat market, jadi dikerjakan sebagai slice tersendiri sebelum auction.
- Dasar: Pengguna: "lewat command udah cukup sih, tpi tambahin aja di GUI juga."
- Batasan yang sudah berlaku: GQ-061 melarang pajak per transaksi, jadi transfer memindahkan saldo tanpa potongan. Setiap transfer harus tercatat di ledger dengan alasan sendiri, dan saldo tidak boleh menjadi negatif.
- Terbuka: sintaks command dan nama node permission; batas nominal atau cooldown; apakah penerima harus online; konfirmasi atau pembatalan; perilaku bila pengirim dan penerima adalah orang yang sama; dan tampilan riwayat transfer.

### GQ-078: Item listing yang kedaluwarsa atau tidak terjual kembali ke penjual

- Tanggal: 2026-11-23. Status: Disepakati pengguna.
- Keputusan: Barang yang tidak laku atau sudah kedaluwarsa dikembalikan kepada penjual. Ini menjawab bagian "penanganan item yang tidak terjual atau kedaluwarsa" yang masih terbuka di GQ-060.
- Dasar: Pengguna: "kalau barang sudah kadaluwarsa akan balik ke seller."
- Terbuka: bentuk pengembaliannya - langsung ke inventory, ke kotak/klaim penjual, atau sebagai item yang menunggu diambil lewat GUI - serta apa yang terjadi bila inventory penuh atau penjual tidak pernah login lagi. Penjual offline bukan kasus khusus: listing memang asinkron.

### GQ-079: Pembulatan harga toko dihitung per penjualan, bukan per unit

- Tanggal: 2026-11-25. Status: Disepakati pengguna. Mengoreksi implementasi GQ-074, bukan aturannya.
- Keputusan: total satu penjualan dihitung sebagai jumlah persentase tiap unit, lalu dibagi 100 **sekali** di akhir. Tidak ada batas jumlah penjualan, tidak ada cap harian. Penjualan yang totalnya membulat ke 0 ditolak (`SHOP_TOO_SMALL`) supaya barang tidak diambil gratis.
- Dasar: Pengguna: "jangan adakan batasan, turunkan saja harga nya", setelah memilih opsi "ubah cara hitung: bulatkan total, bukan per unit".
- Alasan: kode lama membulatkan tiap unit ke minimal 1 Scrip. Untuk item 1 Scrip, itu mengubah lantai 40% menjadi lantai 100%: satu stack gandum tetap 64 Scrip berapa pun yang dibuang, dan farming mengalahkan mining tanpa batas. GQ-074 sebenarnya sudah benar; implementasinya yang tidak setia.
- Efek: stack item 1 Scrip 64 → 43, dua stack 128 → 69, item 2 Scrip 80 → 87, item 25 Scrip 1090 → 1097. Perubahan hanya menyentuh harga rendah, karena di harga tinggi lantai per unit tidak pernah aktif.
- Masih terbuka: ambang 16 unit berlaku **per penjualan**, jadi menjual 16 berkali-kali tidak pernah kena penalti. Menutupnya butuh Scrip pecahan, penghitung unit dengan jendela waktu, atau level harga yang membuat putaran itu tidak menarik — belum dipilih.

### GQ-080: Toko hanya membeli barang yang pasokannya dibatasi dunia

- Tanggal: 2026-11-29. Status: Disepakati pengguna (arahnya: "farm yg di overworld aja"). Menggantikan tabel harga GQ-075.
- Keputusan: penjual hanya membeli barang yang **pasokannya dibatasi dunia, bukan waktu bermain**. Mining dan loot struktur lolos; hasil farm tidak. `defaultPrice` menjadi **0**, jadi barang yang tidak disebut ditolak, bukan dibayar 1 Scrip.
- Mekanisme: yang dibeli adalah **bentuk mentah**, bukan olahan. Iron golem menjatuhkan `iron_ingot`, jadi ingot ditolak dan `raw_iron` (hanya dari blok tambang) yang dibeli. Hal yang sama untuk `raw_gold` melawan gold farm dan `raw_copper` melawan drowned.
- Bukti: diperiksa langsung dari loot table 1.21.1, bukan dari ingatan. `raw_iron`, `raw_gold`, `raw_copper` hanya muncul di loot table **blok**; tidak ada mob, chest, pot, atau archaeology yang menghasilkannya.
- Dasar aritmatika: pendapatan = harga x unit/jam. Gold farm terbaik = 14.400 ingot/jam, butuh harga 0,02 Scrip agar setara anchor 300/jam. Scrip integer dan GQ-079 menetapkan tidak ada pecahan, jadi satu-satunya harga bulat yang mempertahankan anchor adalah **nol**. Menurunkan harga tidak menyelesaikan ini dan lantai 40% juga tidak: 40% dari pendapatan tak terbatas tetap tak terbatas.
- Harga baru (12 item): ancient_debris 150, echo_shard 250, heart_of_the_sea 300, sponge 100, diamond 25, raw_gold 14, raw_iron 8, raw_copper 3, quartz 3, lapis_lazuli 4, coal 3, redstone 2.
- Dihapus: emerald (raid farm: vindicator/evoker), amethyst_shard (cluster tumbuh lagi), semua log (TreeChop), cobblestone (generator), semua crop, semua drop mob (string, bone, gunpowder, leather, feather, ink_sac, slime_ball, honeycomb, blaze_rod, ender_pearl, phantom_membrane, nether_wart), dan semua ingot (diganti bentuk raw).
- `redstone` dipertahankan dengan catatan: satu witch hut kira-kira 150/jam sehingga plafonnya sekitar anchor. Farm empat hut akan melanggarnya; hapus baris itu kalau muncul.
- Terbuka: apakah pemain tetap butuh sumber pendapatan berulang setelah ore menipis. Ore-hotspots membuat pasokan benar-benar langka, jadi jangka panjang faucet ini menyusut sendiri; belum diputuskan apa yang menggantikannya (quest berulang, auction, atau sesuatu yang baru).

### GQ-081: NusaID sebagai identitas pemain di dalam NusaCore

- Tanggal: 2026-12-01. Status: Disepakati pengguna (bentuknya), diimplementasi di NusaCore 0.4.0.
- Keputusan: setiap pemain punya **NusaID** milik server (`NUSA-XXXX-XXXX`), terpisah dari UUID Mojang, dan hanya dipakai di dalam NusaCore. UUID tetap menjadi kunci untuk apa pun yang menyentuh Minecraft (dunia, inventory, statistik). Autentikasi login ditangani mod terpisah, bukan oleh NusaID.
- Alasan: PROD berjalan `online-mode=false`, sehingga UUID diturunkan dari **username**. Pemain yang mengganti nama datang sebagai pemain berbeda, dan wallet, claim, serta keanggotaan guild lama menjadi tidak terjangkau. NusaID adalah yang tetap.
- Bentuk data: empat tabel di database ekonomi — `player_identity`, `player_identity_names`, `player_identity_links`, dan baris versi `identity` di `nusacore_schema`. Satu UUID hanya boleh terhubung ke satu identitas aktif (UNIQUE index penuh, bukan index parsial: SQLite tidak bisa membaca `revoked_at` tabel lain, dan aturan yang hanya ada di Java akan terlewat). Satu NusaID boleh mengumpulkan beberapa UUID — itulah riwayat pergantian nama.
- Terbuka dan harus dinyatakan jujur: `relink` hanya memindahkan **tautan akun**, bukan uang/claim/guild, karena semuanya masih di-key UUID. Memindahkan aset adalah operasi terpisah dan sengaja belum dibuat karena tidak bisa dibatalkan. Kalau pengguna ingin "kembalikan wallet lama", itu permintaan berbeda dari "tempelkan akun ini ke NusaID saya".
- Revoke menghapus tautan, bukan hanya menandai: kalau tautan dipertahankan, aturan satu-identitas-per-UUID akan membuat pemain tidak pernah bisa mendaftar lagi. Baris identitas dan riwayat nama tetap disimpan.
- Node: `nusacore.identity.view` (lihat NusaID sendiri dan cari pemain online) dan `nusacore.identity.admin` (relink, revoke). Yang kedua tidak diimplikasikan node mana pun.

### GQ-082: `/pay` antar pemain dan halaman Profil

- Tanggal: 2026-12-02. Status: diimplementasi di NusaCore 0.4.0; **kebijakan di bawah belum dikonfirmasi eksplisit oleh pengguna** (jawaban terakhir hanya "continue").
- Koreksi UI (0.4.1): pengguna meminta tampilan buku lama dikembalikan. Bookmark Profil tidak ditampilkan sampai desainnya disetujui. `/pay` dan `/nusaid` tetap tersedia.
- Keputusan bentuk: satu transfer adalah **satu transaksi database**, bukan dua tulis terpisah. Baris pengirim (`TRANSFER_OUT`) dan baris penerima (`TRANSFER_IN`) commit bersama kedua saldo; kalau langkah kedua gagal, langkah pertama ikut batal. Ini aturan `context.md` bagian 6, dan alasan `/pay` tidak dibangun dari dua `change(...)`.
- Idempotensi dan alamat: pesan konfirmasi membawa satu **operation id** acak dan **UUID penerima**; klik ganda menjalankan command yang sama dengan id yang sama, sehingga menemukan baris pengirim, mencocokkan seluruh niat, lalu mengembalikan `REPLAYED` dengan saldo asli. UUID mengunci penerima yang ditampilkan, jadi nama yang berpindah tangan di antara prompt dan klik tidak bisa mengalihkan pembayaran. Halaman Profil memakai operation id acak baru per pembayaran; request panel sudah dideduplikasi lewat request id sebelum handler berjalan. Tidak ada Scrip kedua yang berpindah.
- Default yang dipakai: hanya pemain **online** (nama bukan alamat yang stabil saat `online-mode=false`), **tanpa cap jumlah**, **tanpa biaya/pajak per transaksi** (GQ-061), dua langkah dengan konfirmasi yang menampilkan nama + NusaID + guild penerima, dan pembayaran ke diri sendiri ditolak.
- Gagal dengan aman: saldo kurang dan overflow membatalkan seluruh transaksi; pemain offline dan target diri sendiri ditolak sebelum tulis.
- Node: `nusacore.currency.pay` untuk `/pay` dan tombol bayar, `nusacore.profile.view` untuk membuka halaman Profil (read-only).
- Terbuka: apakah `/pay` boleh ke pemain offline lewat NusaID (butuh alamat yang tidak berubah saat rename), apakah perlu batas harian, dan apakah penerima perlu mengonfirmasi sebelum Scrip masuk.

### GQ-083: Katalog admin untuk NPC Penjual

- Status: pengguna menyetujui mockup dan alur pada 2026-12-03 untuk implementasi dan uji lokal. Deploy tidak termasuk persetujuan itu.
- Satu katalog berlaku untuk semua NPC Penjual. `/shop admin` membuka editor terpisah: cari item, bandingkan harga aktif dengan harga baru, tambah dari daftar yang disetujui, atau keluarkan item dengan konfirmasi. Daftar menggunakan halaman, bukan scroll. Buku `/menu` dan layar jual pemain tetap.
- Daftar persetujuan GQ-080 terpisah dari daftar harga aktif. Mengeluarkan item tidak menghapus persetujuannya atau barang milik pemain; item itu bisa dimasukkan lagi dengan harga yang dipilih admin. Item di luar persetujuan tidak bisa ditambahkan atau diberi harga melalui editor. Rumus bulk dan `defaultPrice: 0` tetap.
- Panduan penggunaan dan kontrak penyimpanan: [Shop setup](shop-setup.md#admin-catalog).

### GQ-084: Item di tangan di katalog Penjual

- Tanggal: 2026-12-06. Status: permintaan pengguna, diimplementasi di NusaCore 0.4.2-dev.
- D1: `+ Tambah item` membuka popup dengan tepat dua sumber, `Pilih dari daftar` dan `Item di tangan`, plus `Batal`.
- D2: memilih item di tangan langsung membuka tiket "set harga" yang sudah ada, bukan daftar antara.
- D3: setiap langkah menampilkan ikon dan nama item, sehingga admin selalu melihat barangnya dan tidak menambah buta dari teks.
- D4: item di tangan boleh item terdaftar apa pun, vanilla atau mod. Tidak ada filter item teknis di tugas ini.
- D5: item yang sudah punya harga bisa diubah atau dikeluarkan tanpa memegangnya. Memegang hanya wajib untuk menambah item di luar roster.
- D6: server membaca tangan utama admin sendiri. Klien hanya mengirim permintaan ADD biasa dan tidak pernah menyatakan apa yang dipegang.
- D7: format jaringan `nusacore:shop_admin_v1` dan `nusacore:shop_admin_request_v1` tetap byte-compatible; tidak ada payload baru.
- Menggantikan kalimat GQ-083 "Item di luar persetujuan tidak bisa ditambahkan atau diberi harga melalui editor". Roster GQ-080 tetap menjadi isi `Pilih dari daftar`, dan rumus bulk serta `defaultPrice: 0` tidak berubah.
- Panduan penggunaan: [Shop setup](shop-setup.md#admin-catalog).

### GQ-085: Toko menjual hanya dari stok yang dibeli dari pemain

- Tanggal: 2026-12-10. Status: disepakati pengguna, **belum diimplementasi**. Ditunda dengan sadar: "biarkan player kumpulin uang dlu".
- Keputusan: kalau sisi beli dibuat, stoknya **finite**, yaitu barang yang sudah dibeli toko dari pemain lalu dijual kembali. NPC tidak punya stok tak terbatas.
- Alasan: stok tak terbatas adalah faucet kedua tanpa batas dunia, bertentangan dengan logika GQ-080 yang menolak pendapatan tanpa batas pasokan. Stok hasil jualan pemain membuat toko tetap terikat pasokan dunia dan memberi pembelian pemain lawan jual pemain.
- Alasan penundaan: ekonomi saat ini masih fase pengumpulan Scrip; membuka sisi beli sebelum ada yang menabung hanya memutar uang kembali ke toko.
- Terbuka: selisih harga beli/jual, batas stok per item dan cara menampilkannya, penyimpanan stok lintas restart dan saat katalog dikeluarkan/diubah, serta apakah membeli dari toko menyentuh penalti bulk penjual.

## Rekomendasi teknis yang belum disepakati

### Satu engine, dua scope

Gunakan satu engine dan schema bersama dengan scope `PERSONAL` dan `GUILD`, tetapi tampilkan dua tipe quest yang berbeda di UI. Objective, validasi, tracker, storage dan idempotency dapat dipakai bersama tanpa menggabungkan kepemilikan reward.

```text
QuestDefinition
- id
- scope: PERSONAL | GUILD
- objective
- target
- reset policy
- rewards

QuestProgress
- quest id
- scope owner: player UUID atau guild UUID
- cycle
- progress
- completed/rewarded state
```

Personal quest menggunakan owner pemain. Guild quest menggunakan owner guild dan mencatat kontributor anggota. Satu event dapat masuk ke dua tracker apabila kedua objective cocok.

### Ledger kontribusi

Kontribusi sebaiknya dicatat sebagai ledger append-only atau event yang dapat diaudit, lalu diringkas untuk dashboard. Angka leaderboard tidak boleh menjadi satu kolom yang bisa diubah tanpa jejak. Rekomendasi ini belum menjadi keputusan storage.

### Tiga saldo terpisah

Rekomendasi saat ini: PP, GP dan uang adalah tiga saldo berbeda tanpa konversi implisit. GP disimpan sebagai progression guild untuk tree. Uang dipakai untuk transaksi ekonomi yang sudah disepakati. PP disimpan sebagai progression personal. Keputusan kontrak data dan command masih terbuka.

## Keputusan terbuka berikutnya

1. ~~Nilai harga pembelian guild dan keseimbangannya terhadap reward quest dalam Scrip~~ — diselesaikan GQ-075 (2500 sekali bayar, rename 500, deskripsi 250, refund 50%, cap 20); nama Scrip dan wallet integer sudah ditetapkan.
2. Formula refund disband dan penerima refund.
3. Biaya title versus description, frekuensi perubahan dan konfirmasi pembayaran.
4. GQ-029/GQ-030 menetapkan penerima bonus dan total Scrip tetap yang dibagi proporsional. GQ-031 mengunci item pool dinamis berbatas, GQ-032 mengunci pembagian item, dan GQ-033 mengunci minimum kontribusi per quest. Masih terbuka: nilai formula, bentuk ambang, bobot objective, pembulatan/sisa budget, tie-breaker/seed, kondisi tanpa penerima, dan hak bonus saat leave/kick/offline.
5. GQ-035 sampai GQ-037 menetapkan sumber kontribusi v1 guild quest + referral, kredit referral hanya untuk pengundang, dan satu kredit sukses per UUID pemain yang direkrut. GQ-038 menambahkan Scrip satu kali untuk pengundang dan GQ-039 menetapkan nominal tetap server. Masih perlu batas referral, attribution beberapa undangan, budget, dan koreksi admin.
6. GQ-034 mengunci leaderboard lifetime + season; masih perlu definisi season aktif, reset, actor reset dan tie-breaker.
7. Syarat minimum kontribusi untuk referral qualified.
8. Reward referral, batas referral dan expiry invite.
9. Siapa yang boleh invite secara praktis, walaupun Member sudah diizinkan invite.
10. Aturan kick, leave, rejoin dan cooldown pindah guild.
11. GQ-040 mengunci guild tree sebagai unlock permanen dengan GP, owner-only, tanpa reset/refund v1. GQ-041 menetapkan fokus efek ekonomi terukur, GQ-042 memasukkan tax lahan + guild ke v1, dan GQ-043 menetapkan pembayaran dari wallet pribadi pemilik masing-masing. Masih perlu node, branch/prasyarat, biaya GP/uang, cara pembayaran, penerima tax, jadwal, efek, tax modifier, dan status asset/tagihan setelah transfer atau disband.
12. Hubungan guild dengan klaim: identitas saja, akses bersama atau kepemilikan guild.
13. Objective quest admin, jadwal/reset, aktivasi, perubahan definisi dan kontribusi offline.
14. Inventory penuh, delivery reward, retry, restart dan disconnect.
15. Command, permission node, payload, language keys, migration, tick budget dan verifikasi dua akun.
16. Transfer langsung Scrip antar pemain pada v1; fitur perdagangan dari GQ-028 tetap dijadwalkan untuk update berikutnya.
17. GQ-044 sampai GQ-048 menetapkan claim gratis dibuat, pajak tetap berjalan saat pemilik offline, pembayaran manual/autodebit opsional, interaksi non-admin terkunci saat suspended, dan pemulihan otomatis setelah seluruh tunggakan lunas. GQ-049 menetapkan autodebit aktif tetap dicoba saat offline. GQ-050 mengunci invoice + grace period + suspended, GQ-051 menetapkan siklus tetap 30 hari, dan GQ-052 menetapkan tax sink. GQ-057 memilih tax claim berbasis jarak dari spawn dengan tariff/cap server. Masih perlu nilai rate/cap dan formula/metrik, lintas dimensi, perubahan `/setworldspawn`, durasi grace, tagihan pertama, denda, node admin, pengecualian claim administrator, percobaan ulang/prioritas autodebit, cicilan, server mati, otomasi/efek dunia, migrasi claim lama, dan perlakuan unclaim/reclaim.
18. GQ-053 menetapkan tax guild menunggak tidak men-suspend guild, GQ-054 menetapkan pokok saja tanpa late fee, dan GQ-055 menetapkan debt ikut guild saat transfer ownership serta Owner baru menanggung. Masih perlu batas debt, urutan pelunasan, autodebit setelah transfer, perlakuan disband, perlakuan waktu server mati, dan akumulasi invoice selama overdue.
20. GQ-071 digantikan GQ-072 (2026-11-23): transport dibebankan sebagai biaya revival kuda, bukan lisensi sekali bayar. Alasannya mod kuda yang terpasang sudah memiliki seluruh siklus hidup kuda, sehingga lisensi adalah sistem kepemilikan kedua tanpa tuas penegakan.
21. GQ-073 (2026-11-23): cap kuda per pemain, dihitung dari roster mod kuda, bukan tabel sendiri. Kuda mati dan anak kuda ikut dihitung; taming ditolak sebelum flag tamed ditulis, breeding ditolak sebelum foal ada. Terbuka: kuda milik pemain offline yang dibiakkan orang lain.
22. GQ-074 dan GQ-075 (2026-11-23): parameter harga bulk disepakati (ambang 16 unit, turun 2% per unit, lantai 40%, pulih 1% per jam, hanya untuk penjual dan item itu). Satu paket angka ekonomi juga disepakati: pajak aset 1000/200/5000 dengan frontier 3 km, pajak clan 300, guild 2500/500/250 dengan refund 50% dan cap 20, revival 150, cap kuda 2. `nusacore-transport.json` sudah mati sejak GQ-072.

23. GQ-080 (2026-11-29) mengganti tabel harga GQ-075. Toko hanya membeli 12 barang berbentuk mentah yang pasokannya dibatasi dunia (ore dan loot struktur), `defaultPrice` menjadi 0. Farm enam besar (gold, iron, drowned, raid, witch, dan generator/crop) tidak lagi bernilai apa pun. Alasan: gold farm terbaik 14.400 ingot/jam, sehingga harga bulat yang mempertahankan anchor 300/jam adalah nol.

24. GQ-084 (2026-12-06): katalog Penjual menerima item di tangan utama admin sebagai sumber tambahan di samping roster GQ-080. Item terdaftar apa pun boleh ditambahkan sambil dipegang; item yang sudah berharga tetap bisa diubah atau dikeluarkan tanpa memegangnya. Popup menampilkan ikon dan nama, dan server membaca tangan sendiri; format jaringan tidak berubah.

25. GQ-085 (2026-12-10): sisi beli toko memakai stok finite dari barang yang sudah dibeli pemain, bukan stok NPC tak terbatas. Belum diimplementasi dan ditunda sampai pemain mengumpulkan Scrip. Terbuka: selisih harga, batas dan tampilan stok, persistensi lintas restart, dan interaksinya dengan penalti bulk.

19. GQ-060 sampai GQ-070 (2026-11-23) mengubah lingkup tax dan ekonomi: auction tanpa biaya (GQ-060), tax hanya aset/perusahaan/clan/transportasi (GQ-061), tax perusahaan ditunda (GQ-062), tax clan hanya ke owner (GQ-063), harga jual bulk turun per pemain per item dan pulih perlahan (GQ-064, GQ-070), tax aset berpola cincin dari lobby/maincity dengan sabuk murah 1-2.5 km dan frontier mahal di atas 2.5 km (GQ-065, GQ-068), tax clan sebagai biaya berulang di atas harga pembuatan (GQ-069), tax transportasi harga tetap (GQ-066), dan Easy NPC sebagai usulan basis NPC (GQ-067). Masih terbuka: nilai harga dasar/minimum/frontier dan batas 2 atau 3 km (masuk config), bentuk interpolasi, metrik jarak dan lintas dimensi, perilaku saat `/setlobby` dipindah, nominal dan siklus tax clan, serta laju pemulihan harga bulk.

## Earlier proposed implementation order (superseded)

The following sequence is retained as proposal history, not an active second baseline. GQ-056 later approved the phase baseline and first implementation slice; use the approved phase baseline below together with each decision's open gates. Neither sequence implies that its phases are already implemented.

1. Sepakati ekonomi dasar: currency, harga guild, wallet owner, biaya perubahan dan refund.
2. Bangun currency service dan storage yang dapat dipakai guild serta quest.
3. Bangun guild core: create, about, owner/member, invite/referral, leave, kick, transfer dan disband.
4. Bangun contribution ledger dan dashboard view.
5. Bangun guild tree read/write owner-only dan GP ledger.
6. Bangun quest engine admin dengan personal/guild scope, objective events dan idempotent reward delivery.
7. Integrasikan PP, GP, uang dan item pada reward definitions.
8. Port section Guild dan Quest ke menu setelah shell/section boundary disepakati.
9. Uji dua akun, restart, permission, biaya gagal, referral abuse, leave/kick, transfer dan duplicate delivery.

## Approved phase baseline and proposed dependency order

Status: GQ-056 approved baseline (2026-11-07); only phase 1 is implemented. Phases 2–9 remain a dependency plan, not completed work or unconditional authorization to collect tax. Phase 1 Currency + Scrip ledger is present in code; see [`currency-ledger.md`](currency-ledger.md). Phase 2 has a separate draft brief at [`tax-invoice.md`](tax-invoice.md); gameplay gates there remain unresolved and collection is not authorized by that brief.

1. **Currency + Scrip ledger:** wallet integer, transaksi atomic, admin grant, reward/refund entry, saldo awal 0, default-deny.
2. **Tax dan invoice engine:** claim tax dan guild tax, siklus 30 hari, invoice/grace/past_due/suspended untuk claim, pokok-only debt guild, manual payment, autodebit opsional termasuk offline, tax sink, dan audit ledger.
3. **Guild core:** create dengan satu harga global, About, Owner/Member, batas member tetap, invite/referral, leave, kick, transfer ownership, disband dan debt transfer.
4. **Contribution ledger + dashboard:** guild quest/referral sources, lifetime + season, kredit pengundang, satu sukses referral per UUID, dan ranking view.
5. **GP + guild tree:** GP balance, permanent owner-only unlock, member read-only view, capped economic effects dan tax modifier interface.
6. **Quest engine admin:** definitions, personal/guild scopes, objective events, per-quest minimum contribution, progress snapshots, reset/cycle policy dan idempotent completion.
7. **Reward delivery:** PP, Scrip, item budget dinamis berbatas, stackable proportional allocation, non-stackable weighted draw, pending reward, offline delivery dan duplicate protection.
8. **Menu integration:** Guild About/dashboard/manage/tree/quest/tax views, owner/member controls, pending/error/empty states, command hints, lang keys, payload capabilities dan responsive layouts.
9. **Acceptance:** dua akun, LuckPerms/default-deny, restart, offline autodebit, past_due/grace/suspended claim, automatic recovery, guild debt transfer, disband/refund, referral abuse, item delivery failure, and server-stop recovery.

### Definition of done per phase (requirements, not completion claims)

- Server remains authoritative and every mutating action has a command, permission node, bounded payload and idempotent result.
- SQL stays behind `core/storage`; tick code reads cache/state and never performs disk I/O.
- State survives restart, and failed payment/reward does not create or destroy Scrip/items twice.
- UI shows actual stored state, including invoice, debt, suspended, pending reward, empty and error states.
- Tests cover permission denial, two-account behavior, offline completion, reconnect, duplicate request, and worker/server-thread boundaries.
- No contract-player shop is implemented until the separate voting/spec decision recorded in GQ-005.

## Batas yang dibawa dari proyek

- Server authoritative. Client hanya menampilkan view yang disetujui server dan mengirim request yang divalidasi.
- Setiap aksi memiliki command dan permission node default-deny.
- SQL hanya berada di `core/storage`; tick thread tidak menyentuh disk.
- Teks berada di `core/message` dan lang files.
- Menu menggunakan `Screen` dan HUD, bukan chest GUI.
- Tidak ada kontrak antar pemain sebelum hasil voting dan spesifikasi berikutnya.
- Tidak ada dependensi eksternal tanpa pembicaraan terlebih dahulu.
