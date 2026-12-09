package com.dave.nusacore.core.message;

import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.quest.QuestReward;
import com.dave.nusacore.core.tax.TaxResult;

import java.util.Locale;
import java.util.Optional;

/**
 * The Indonesian sentences the /menu pages show, kept out of the chat catalog on purpose.
 *
 * <p>Chat answers are English; the menu is Indonesian throughout, the same rule the claim menu and the shop already
 * follow. Every guild and tax outcome therefore gets its own sentence here rather than being printed from
 * {@link GuildText}, so a panel never switches language halfway down.
 *
 * <p>Keys are derived from the outcome's enum name, which is what makes coverage testable: a new status that nobody
 * translated fails {@code PanelTextTest} instead of showing a raw key to a player.
 */
public final class PanelText {
    public static final String GUILD_PREFIX = "nusacore.panel.guild.";
    public static final String TAX_PREFIX = "nusacore.panel.tax.";
    public static final String CLAIM_PREFIX = "nusacore.panel.claim.";
    public static final String PAY_PREFIX = "nusacore.panel.pay.";
    public static final String QUEST_PREFIX = "nusacore.panel.quest.";

    /* rail */
    public static final String PAGE_LAND = "Tanah";
    public static final String PAGE_ACCESS = "Akses";
    public static final String PAGE_CLAIMS = "Klaim";
    public static final String PAGE_GUILD = "Guild";
    public static final String PAGE_QUEST = "Quest";
    public static final String PAGE_TAX = "Pajak";
    public static final String PAGE_PROFILE = "Profil";
    public static final String PAGE_CONTRACTS = "Kontrak";

    /* profile page */
    public static final String PROFILE_BALANCE = "Saldo %s Scrip";
    public static final String PROFILE_GUILD = "Guild %s";
    public static final String PROFILE_NO_GUILD = "tanpa guild";
    public static final String PROFILE_CLAIMS = "Klaim %s / %s blok";
    public static final String PROFILE_NUSAID = "NusaID %s";
    public static final String PROFILE_NO_NUSAID = "NusaID belum tercatat";
    public static final String PROFILE_PLAYERS = "Pemain online";
    public static final String PROFILE_NO_PLAYERS = "Tidak ada pemain lain yang online.";
    public static final String PROFILE_PAY = "Bayar";
    public static final String PROFILE_PAY_AMOUNT = "Jumlah Scrip";

    /* claim page */
    public static final String CLAIMS_ALLOWANCE = "Jatah %s / %s blok";
    public static final String CLAIMS_ADD = "+ Tambah klaim";
    public static final String CLAIMS_AREA = "%s×%s";
    public static final String CLAIMS_FREE_LEFT = "sisa %s blok gratis";
    public static final String CLAIMS_NO_TRUST = "tanpa akses lain";
    public static final String CLAIMS_TRUST = "%s dipercaya";
    public static final String CLAIMS_TRUST_ADD = "Tambah akses";
    public static final String CLAIMS_TAX_CLEAR = "Tidak ada tunggakan";
    public static final String CLAIMS_TAX_OWED = "Tunggakan %s Scrip";
    public static final String CLAIMS_TAX_SUSPENDED = " · %s klaim ditangguhkan";
    public static final String CLAIMS_AUTODEBIT = "Potong otomatis";
    public static final String CLAIMS_TRUST_HINT = "Nama pemain";
    public static final String CLAIMS_EMPTY = "Belum punya klaim";
    public static final String CLAIMS_EMPTY_HINT = "Tekan Tambah klaim untuk memegang tongkat klaim.";

    /* player picker */
    public static final String PICKER_OPEN = "Pilih pemain";
    public static final String PICKER_TITLE = "Pilih pemain";
    public static final String PICKER_SEARCH = "Cari nama…";
    public static final String PICKER_EMPTY = "Tidak ada pemain yang cocok";
    public static final String PICKER_ONLINE = "online";
    public static final String PICKER_OFFLINE = "offline";
    public static final String PICKER_CANCEL = "Batal";
    public static final String PICKER_HINT = "Klik nama untuk mengisi kolom.";

    /* quest page */
    public static final String QUEST_TAB_DAILY = "Harian";
    public static final String QUEST_TAB_NORMAL = "Biasa";
    public static final String QUEST_DAILY_EMPTY = "Belum ada quest harian hari ini.";
    public static final String QUEST_NORMAL_EMPTY = "Belum ada quest lain.";
    public static final String QUEST_DAILY_NOTE = "Reset tiap 00.00 UTC";
    public static final String QUEST_POINTS_CHIP = "%s poin";

    /* page titles and subtitles */
    public static final String GUILD_NO_GUILD = "Belum punya guild";
    public static final String GUILD_NO_GUILD_SUB = "Buat sendiri, atau terima undangan yang masuk.";
    public static final String GUILD_MEMBERS = "Anggota";
    public static final String GUILD_INVITES = "Undangan";
    public static final String GUILD_DIRECTORY = "Guild di server";
    public static final String GUILD_NONE_ON_SERVER = "Belum ada guild di server ini.";
    public static final String GUILD_OWNER = "pemilik";
    public static final String GUILD_MEMBER = "anggota";
    public static final String GUILD_INVITE = "Undang pemain";
    public static final String GUILD_ACCEPT = "Terima";
    public static final String GUILD_LEAVE = "Keluar";
    public static final String GUILD_KICK = "Keluarkan";
    public static final String GUILD_MANAGE = "Kelola guild";
    public static final String GUILD_CREATE = "Buat guild";
    public static final String GUILD_RENAME = "Ganti nama";
    public static final String GUILD_DESCRIBE = "Ubah deskripsi";
    public static final String GUILD_TRANSFER = "Alihkan";
    public static final String GUILD_DISBAND = "Bubarkan";
    public static final String GUILD_CAP = "%s / %s anggota";
    public static final String GUILD_CAP_NONE = "%s anggota";
    public static final String GUILD_FOUNDED = "Berdiri %s";
    public static final String GUILD_PRICE_UNSET = "Harga belum diatur server";
    public static final String GUILD_CONFIRM = "Yakin? Tekan sekali lagi.";
    public static final String GUILD_NAME_HINT = "Nama guild (3-24 huruf)";
    public static final String GUILD_DESCRIPTION_HINT = "Deskripsi (maks 128)";
    public static final String GUILD_TARGET_HINT = "Nama pemain";
    public static final String GUILD_MEMBER_COUNT = "%s anggota";

    public static final String QUEST_POINTS = "%s poin";
    public static final String QUEST_EMPTY = "Belum ada quest di server ini.";
    public static final String QUEST_DONE = "Selesai";
    public static final String QUEST_PERSONAL = "pribadi";
    public static final String QUEST_GUILD = "guild";
    public static final String QUEST_PROGRESS = "%s / %s";

    /* contract page */
    public static final String CONTRACT_TAB_BOARD = "Papan";
    public static final String CONTRACT_TAB_MINE = "Kontrakku";
    public static final String CONTRACT_TAB_PUBLISH = "Pasang";
    public static final String CONTRACT_BOARD_EMPTY = "Belum ada kontrak terbuka.";
    public static final String CONTRACT_BOARD_HINT = "Pasang satu dari tab Pasang, atau ambil yang ada.";
    public static final String CONTRACT_MINE_EMPTY = "Belum ada kontrak milikmu.";
    public static final String CONTRACT_MINE_HINT = "Kontrak yang kamu ambil atau pasang muncul di sini.";
    public static final String CONTRACT_TAKE = "Ambil";
    public static final String CONTRACT_RELEASE = "Lepas";
    public static final String CONTRACT_CANCEL = "Batalkan";
    public static final String CONTRACT_CANCEL_CONFIRM = "Yakin?";
    public static final String CONTRACT_FROM = "dari %s";
    public static final String CONTRACT_PUBLISHED_BY_ME = "kamu pasang";
    public static final String CONTRACT_WAITING = "menunggu pengambil";
    public static final String CONTRACT_TAKEN_BY = "diambil %s";
    public static final String CONTRACT_REWARD = "%s Scrip";
    public static final String CONTRACT_PROGRESS = "%s / %s";
    public static final String CONTRACT_TITLE = "Judul";
    public static final String CONTRACT_KIND = "Jenis";
    public static final String CONTRACT_SUBJECT = "Subjek";
    public static final String CONTRACT_TARGET = "Target";
    public static final String CONTRACT_ESCROW = "Hadiah";
    public static final String CONTRACT_CHANGE = "Ubah";
    public static final String CONTRACT_NEXT = "Ganti";
    public static final String CONTRACT_UNSET = "belum diisi";
    public static final String CONTRACT_ANY = "apa saja";
    public static final String CONTRACT_PUBLISH = "Pasang kontrak";
    public static final String CONTRACT_PUBLISH_HINT = "Escrow diambil sekarang dan dibayar sekali ke pengambil.";
    public static final String CONTRACT_TITLE_HINT = "Judul kontrak (3-48)";
    public static final String CONTRACT_SUBJECT_HINT = "Id blok/item/entitas, atau any";
    public static final String CONTRACT_TARGET_HINT = "Jumlah target";
    public static final String CONTRACT_ESCROW_HINT = "Hadiah Scrip";
    public static final String CONTRACT_SUMMARY = "Escrow %s Scrip · saldo %s → %s";
    public static final String CONTRACT_WALLET_NOT_READY = "Saldo Scrip belum tersedia.";
    public static final String CONTRACT_NO_PERMISSION = "Kamu tidak punya izin memasang kontrak.";
    public static final String CONTRACT_SCOPE_HINT = "Hanya kamu yang bisa memajukan kontrak yang kamu ambil.";

    /**
     * What a quest asks, in the menu's own language.
     *
     * <p>The subject is a registry id. It is shown with its namespace removed and underscores turned into spaces, so a
     * player reads "pasang oak log" instead of "pasang minecraft:oak_log". The server writes the hint once so the client
     * never has to know a registry.
     */
    public static String objective(com.dave.nusacore.core.quest.QuestObjective objective) {
        String subject = shortId(objective.subject());
        boolean any = subject.isEmpty();
        return switch (objective.kind()) {
            case BLOCK_BREAK -> any ? "Hancurkan blok apa saja" : "Hancurkan " + subject;
            case BLOCK_PLACE -> any ? "Pasang blok apa saja" : "Pasang " + subject;
            case ENTITY_KILL -> any ? "Kalahkan apa saja" : "Kalahkan " + subject;
            case ENTITY_BREED -> any ? "Ternakkan hewan apa saja" : "Ternakkan " + subject;
            case ITEM_CRAFT -> any ? "Buat item apa saja" : "Buat " + subject;
            case ITEM_PICKUP -> any ? "Ambil item apa saja" : "Ambil " + subject;
            case ITEM_CONSUME -> any ? "Pakai item apa saja" : "Pakai " + subject;
            case ADMIN -> "Ditandai admin";
        };
    }

    /** A registry id as a player reads it: no namespace, spaces for underscores. */
    public static String shortId(String id) {
        if (id == null || id.isEmpty()) return "";
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        return path.replace('_', ' ');
    }

    public static final String TAX_TITLE = "Pajak";
    public static final String TAX_CLEAR = "Tidak ada tagihan";
    public static final String TAX_CLEAR_SUB = "Semua pajakmu sudah lunas.";
    public static final String TAX_ARREARS = "Tunggakan %s Scrip";
    public static final String TAX_SUSPENDED = "%s klaim ditangguhkan sampai lunas";
    public static final String TAX_SUSPENDED_NONE = "Tidak ada klaim yang ditangguhkan";
    public static final String TAX_PAY = "Bayar %s";
    public static final String TAX_PAY_SHORT = "Bayar";
    public static final String TAX_AUTODEBIT = "Potong otomatis dari saldo";
    public static final String TAX_AUTODEBIT_ON = "AKTIF";
    public static final String TAX_AUTODEBIT_OFF = "MATI";
    public static final String TAX_OVERDUE = "lewat %s hari";
    public static final String TAX_DUE_IN = "%s hari lagi";
    public static final String TAX_DUE_TODAY = "jatuh tempo hari ini";
    public static final String TAX_INVOICE_ASSET = "Pajak aset · klaim %s";
    public static final String TAX_INVOICE_CLAN = "Pajak guild · %s";

    public static final String CLAIMS_NONE = "Belum punya klaim";
    public static final String CLAIMS_NONE_SUB = "Berdiri di chunk yang belum diklaim lalu pilih Tanah.";
    public static final String CLAIMS_SLOT = "%s dari %s jatah terpakai";
    public static final String CLAIMS_TRUSTED = "%s dipercaya";
    public static final String CLAIMS_SUSPENDED = "Ditangguhkan: tunggakan %s Scrip";
    public static final String CLAIMS_OPEN_TAX = "Buka Pajak";
    public static final String CLAIMS_RELEASE = "Lepas klaim";
    public static final String CLAIMS_RELEASE_CONFIRM = "Yakin?";
    public static final String CLAIMS_MANAGE = "Atur akses";
    public static final String CLAIM_CHUNK = "chunk %s, %s";
    public static final String CLAIM_CREATED = "Dibuat %s";

    /** The two keys that end a text form. */
    public static final String FORM_HINT = "Enter simpan · Esc batal";

    public static final String LOADING = "Memuat…";
    public static final String UNAVAILABLE = "Data belum tersedia. Coba lagi sebentar lagi.";
    public static final String DENIED = "Kamu tidak punya izin untuk membuka halaman ini.";
    public static final String UNSUPPORTED = "Server ini belum mendukung halaman ini. Perbarui NusaCore di server.";

    private PanelText() { }

    /** The key the server sends for a guild outcome. */
    public static String guildKey(GuildResult.Status status) {
        return GUILD_PREFIX + status.name().toLowerCase(Locale.ROOT);
    }

    /** The key the server sends for a tax outcome. */
    public static String taxKey(TaxResult.Status status) {
        return TAX_PREFIX + status.name().toLowerCase(Locale.ROOT);
    }

    /** The key the server sends for a claim outcome. */
    public static String claimKey(String outcome) {
        return CLAIM_PREFIX + outcome;
    }

    /** The key the server sends for a profile payment outcome. */
    public static String payKey(String outcome) {
        return PAY_PREFIX + outcome;
    }

    /** The key the server sends for a contract outcome. */
    public static String questKey(com.dave.nusacore.core.quest.QuestResult.Status status) {
        return QUEST_PREFIX + status.name().toLowerCase(Locale.ROOT);
    }

    /** The key the server sends for a contract refusal that has no quest status, such as a missing node. */
    public static String questKey(String outcome) {
        return QUEST_PREFIX + outcome;
    }

    /** The sentence for a key, or empty when the panel has none (which a test forbids for real outcomes). */
    public static Optional<String> result(String key, Object... arguments) {
        if (key == null) return Optional.empty();
        String template = template(key);
        if (template == null) return ClaimMenuText.result(key, arguments);
        try {
            return Optional.of(String.format(template, arguments));
        } catch (java.util.IllegalFormatException malformed) {
            return Optional.empty();
        }
    }

    /** True when the panel has a sentence for this key, whatever its placeholders. */
    public static boolean hasText(String key) {
        return template(key) != null || (key != null && ClaimMenuText.resultKeys().contains(key));
    }

    private static String template(String key) {
        if (key == null) return null;
        if (key.startsWith(GUILD_PREFIX)) return guildTemplate(key.substring(GUILD_PREFIX.length()));
        if (key.startsWith(TAX_PREFIX)) return taxTemplate(key.substring(TAX_PREFIX.length()));
        if (key.startsWith(CLAIM_PREFIX)) return claimTemplate(key.substring(CLAIM_PREFIX.length()));
        if (key.startsWith(PAY_PREFIX)) return payTemplate(key.substring(PAY_PREFIX.length()));
        if (key.startsWith(QUEST_PREFIX)) return questTemplate(key.substring(QUEST_PREFIX.length()));
        return switch (key) {
            case com.dave.nusacore.network.PanelActionResultPayload.INVALID_REQUEST ->
                    "Permintaan tidak valid. Buka ulang halaman ini.";
            case com.dave.nusacore.network.PanelActionResultPayload.STALE_MENU ->
                    "Data berubah. Coba lagi.";
            case com.dave.nusacore.network.PanelActionResultPayload.PENDING ->
                    "Permintaan sebelumnya masih diproses.";
            default -> null;
        };
    }

    private static String guildTemplate(String suffix) {
        return switch (suffix) {
            case "created" -> "Guild %s dibuat. %s Scrip terpotong dari saldo.";
            case "disbanded" -> "Guild dibubarkan. %s Scrip dikembalikan.";
            case "renamed" -> "Nama guild sekarang %s. %s Scrip terpotong.";
            case "description_changed" -> "Deskripsi guild diperbarui. %s Scrip terpotong.";
            case "invited" -> "%s diundang. Menunggu dia menerima.";
            case "joined" -> "Kamu sekarang anggota %s.";
            case "declined" -> "Undangan dari %s ditolak.";
            case "left" -> "Kamu keluar dari guild.";
            case "kicked" -> "%s dikeluarkan dari guild.";
            case "ownership_transferred" -> "Kepemilikan guild dialihkan ke %s.";
            case "not_configured" -> "Guild belum diatur di server ini.";
            case "not_ready" -> "Data guild masih dimuat. Coba lagi sebentar lagi.";
            case "storage_error" -> "Perubahan gagal disimpan. Tidak ada yang berubah.";
            case "name_invalid" -> "Nama guild tidak valid (3-24 huruf atau angka).";
            case "name_taken" -> "Nama %s sudah dipakai guild lain.";
            case "name_unchanged" -> "Nama itu sama dengan yang sekarang. Tidak ada yang dipotong.";
            case "description_invalid" -> "Deskripsi tidak valid (maksimal 128 huruf).";
            case "description_unchanged" -> "Deskripsinya sama. Tidak ada yang dipotong.";
            case "already_in_guild" -> "Kamu sudah punya guild.";
            case "no_guild" -> "Kamu belum punya guild.";
            case "not_owner" -> "Hanya pemilik guild yang bisa melakukannya.";
            case "guild_full" -> "Guild sudah penuh.";
            case "insufficient_funds" -> "Scrip tidak cukup untuk ini.";
            case "invite_self" -> "Kamu tidak bisa mengundang dirimu sendiri.";
            case "already_invited" -> "Pemain itu sudah diundang.";
            case "no_invite" -> "Tidak ada undangan untuk itu.";
            case "owner_cannot_leave" -> "Pemilik tidak bisa keluar. Alihkan atau bubarkan dulu.";
            case "cannot_kick_self" -> "Kamu tidak bisa mengeluarkan dirimu sendiri.";
            case "target_not_member" -> "%s bukan anggota guild ini.";
            case "transfer_self" -> "Kamu sudah pemiliknya.";
            case "target_in_guild" -> "Pemain itu sudah punya guild.";
            case "already_applied" -> "Permintaan itu sudah diterapkan.";
            default -> null;
        };
    }

    private static String taxTemplate(String suffix) {
        return switch (suffix) {
            case "paid" -> "Tagihan dibayar. Sisa tunggakan %s Scrip.";
            case "settled" -> "Semua tagihan lunas.";
            case "autodebit_enabled" -> "Potong otomatis dinyalakan.";
            case "autodebit_disabled" -> "Potong otomatis dimatikan.";
            case "not_ready" -> "Data pajak masih dimuat. Coba lagi sebentar lagi.";
            case "issued" -> "Tagihan baru diterbitkan.";
            case "already_issued" -> "Tagihan untuk periode ini sudah ada.";
            case "autodebit_ran" -> "Potong otomatis dijalankan.";
            case "storage_error" -> "Pembayaran gagal disimpan. Tidak ada yang berubah.";
            case "unknown_invoice" -> "Tagihan itu tidak ditemukan.";
            case "already_paid" -> "Tagihan itu sudah lunas.";
            case "insufficient_funds" -> "Scrip tidak cukup untuk membayar.";
            case "not_payer" -> "Tagihan itu bukan milikmu.";
            case "not_configured" -> "Pajak belum diatur di server ini.";
            case "amount_invalid" -> "Jumlah pembayaran tidak valid.";
            default -> null;
        };
    }

    private static String claimTemplate(String suffix) {
        return switch (suffix) {
            case "wand_given" -> "Tongkat klaim ada di tasmu. Klik kanan blok untuk titik 1, lalu blok lain untuk titik 2.";
            case "wand_held" -> "Kamu masih memegang tongkat klaim. Pakai dulu atau batalkan dengan Shift + klik kanan.";
            case "not_configured" -> "Server belum mengaktifkan klaim.";
            case "released" -> "Klaim dilepas.";
            case "trusted" -> "%s sekarang dipercaya di klaim itu.";
            case "untrusted" -> "Akses %s dicabut.";
            case "not_owner" -> "Hanya pemilik klaim yang bisa melakukan itu.";
            case "no_permission" -> "Kamu tidak punya izin untuk aksi ini.";
            case "unknown_claim" -> "Klaim itu tidak ada lagi.";
            case "target_not_found" -> "Pemain %s tidak ditemukan.";
            case "lookup_timeout" -> "Pencarian %s terlalu lama. Coba lagi.";
            case "storage_error" -> "Hasilnya belum pasti. Cek ulang klaimmu.";
            case "arrears" -> "Lunasi %s Scrip pajak sebelum melepas klaim.";
            case "not_ready" -> "Data klaim masih dimuat. Coba lagi sebentar lagi.";
            case "unavailable" -> "Penyimpanan klaim tidak tersedia.";
            default -> null;
        };
    }

    /** A profile payment outcome: how much moved, or why nothing did. */
    private static String payTemplate(String suffix) {
        return switch (suffix) {
            case "sent" -> "%s Scrip terkirim ke %s. Saldo kamu %s Scrip.";
            case "not_enough" -> "Saldo tidak cukup: butuh %s Scrip, tersedia %s.";
            case "overflow" -> "Saldo penerima akan melewati batas. Tidak ada yang berpindah.";
            case "offline" -> "Pemain itu sudah offline. Tidak ada yang berpindah.";
            case "self" -> "Kamu tidak bisa membayar dirimu sendiri.";
            case "invalid" -> "Jumlah Scrip tidak valid.";
            case "no_permission" -> "Kamu tidak punya izin mengirim Scrip.";
            case "not_ready" -> "Data Scrip masih dimuat. Coba lagi sebentar lagi.";
            case "conflict" -> "Permintaan bentrok dengan yang sebelumnya. Tidak ada yang berpindah.";
            case "storage_error" -> "Pembayaran tidak bisa dipastikan. Cek saldo kamu sebelum mencoba lagi.";
            default -> null;
        };
    }

    /** A contract outcome, named by the quest status the repository answered with. */
    private static String questTemplate(String suffix) {
        return switch (suffix) {
            case "published" -> "Kontrak %s dipasang. %s Scrip ditahan.";
            case "taken" -> "Kontrak %s kamu ambil. Progresnya muncul di sidebar.";
            case "released" -> "Kontrak %s kembali ke papan.";
            case "cancelled" -> "Kontrak %s dibatalkan. %s Scrip kembali ke saldo.";
            case "not_enough_scrip" -> "Saldo tidak cukup: butuh %s Scrip.";
            case "contract_taken" -> "Kontrak %s sudah diambil orang lain.";
            case "contract_done" -> "Kontrak %s sudah selesai dan tidak bisa diubah.";
            case "not_taker" -> "Hanya pengambil kontrak yang bisa melepasnya.";
            case "not_publisher" -> "Hanya pemasang yang bisa membatalkan kontrak.";
            case "own_contract" -> "Kamu tidak bisa mengambil kontrakmu sendiri.";
            case "unknown_quest" -> "Kontrak itu sudah tidak ada.";
            case "ambiguous" -> "Ada lebih dari satu kontrak dengan judul itu. Buka ulang halaman dan pilih lagi.";
            case "subject_invalid" -> "Subjek harus id registry yang valid, atau any.";
            case "title_invalid" -> "Judul kontrak harus 3-48 karakter, satu baris.";
            case "target_invalid" -> "Target kontrak tidak valid.";
            case "reward_invalid" -> "Hadiah kontrak tidak valid.";
            case "not_ready" -> "Data kontrak masih dimuat. Coba lagi sebentar lagi.";
            case "storage_error" -> "Perubahan gagal disimpan. Tidak ada yang berubah.";
            case "no_permission" -> "Kamu tidak punya izin untuk aksi kontrak ini.";
            default -> null;
        };
    }

    /** A publishable objective kind as the form names it. */
    public static String kindLabel(com.dave.nusacore.core.quest.QuestObjectiveKind kind) {
        return switch (kind) {
            case BLOCK_BREAK -> "Hancurkan blok";
            case BLOCK_PLACE -> "Pasang blok";
            case ENTITY_KILL -> "Kalahkan entitas";
            case ENTITY_BREED -> "Ternakkan hewan";
            case ITEM_CRAFT -> "Buat item";
            case ITEM_PICKUP -> "Ambil item";
            case ITEM_CONSUME -> "Pakai item";
            case ADMIN -> "Ditandai admin";
        };
    }

    /** A quest reward as one short chip, for example "+50 Scrip" or "+30 GP + 2 item". */
    public static String reward(QuestReward reward, boolean guildScope) {
        if (reward == null || reward.isEmpty()) return "";
        StringBuilder text = new StringBuilder();
        if (reward.points() > 0) {
            if (!text.isEmpty()) text.append(" + ");
            text.append(reward.points()).append(guildScope ? " GP" : " PP");
        }
        if (reward.scrip() > 0) {
            if (!text.isEmpty()) text.append(" + ");
            text.append(reward.scrip()).append(" Scrip");
        }
        if (!reward.items().isEmpty()) {
            if (!text.isEmpty()) text.append(" + ");
            text.append(reward.items().size()).append(" item");
        }
        return text.toString();
    }

    /** A short label for an invoice: what is being taxed, named as a player knows it. */
    public static String invoiceLabel(com.dave.nusacore.core.tax.TaxKind kind, String objectKey) {
        return switch (kind) {
            case ASSET -> String.format(TAX_INVOICE_ASSET, claimLabel(objectKey));
            case CLAN -> String.format(TAX_INVOICE_CLAN, objectKey);
        };
    }

    /** "12, -4" from a claim key such as {@code minecraft:overworld@12,-4}. */
    public static String claimLabel(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) return "?";
        int at = objectKey.lastIndexOf('@');
        return at < 0 ? objectKey : objectKey.substring(at + 1);
    }
}
