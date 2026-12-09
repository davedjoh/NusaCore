package com.dave.nusacore.core.message;

import com.dave.nusacore.core.claim.ClaimMenuView;
import com.dave.nusacore.core.claim.TrustedPermission;

/**
 * Text shared by the claim menu screen, the NusaCore sidebar, and their commands. Indonesian, matching the rest of the
 * player-facing surface; every string here is reachable from the screen or the sidebar so the UI never invents copy.
 */
public final class ClaimMenuText {
    public static final String TITLE = "NusaCore";
    public static final String CLOSE = "Tutup";
    public static final String CLIENT_REQUIRED = "Menu memerlukan client NusaCore dengan protokol menu yang sama.";
    public static final String PLAYER_REQUIRED = "Menu hanya dapat dibuka oleh pemain.";

    /* navigation */
    public static final String NAV_LAND = "Tanah";
    public static final String NAV_TRUST = "Akses";
    public static final String NAV_GUILD = "Guild";
    public static final String NAV_QUEST = "Quest";
    public static final String SOON = "soon";

    /* header */
    public static final String SYNCED = "tersinkron";
    public static final String WAITING = "menunggu";

    public static final String CLAIM_SLOT = "Klaim milikmu";

    /* land page */
    public static final String OWNER = "Pemilik";
    public static final String LOCATION = "Lokasi";
    public static final String CREATED = "Dibuat";
    public static final String EXPIRY = "Kedaluwarsa";
    public static final String EXPIRY_UNSET = "belum diatur";
    public static final String NOT_AVAILABLE = "Tidak tersedia";
    public static final String TRUSTED = "Akses pemain";
    public static final String NONE = "tidak ada";
    public static final String NO_TRUSTED = "Belum ada pemain yang dipercaya.";
    public static final String TRUSTED_WAITING = "Daftar menunggu data dari server.";
    public static final String TRUSTED_OWNER_ONLY = "Kamu tidak memiliki akses untuk melihat daftar ini.";
    public static final String UNKNOWN_SUB = "Menunggu data claim dari server.";
    public static final String WAIT = "Menunggu informasi claim dari server.";
    public static final String NO_OWNER = "Tidak ada pemilik";
    public static final String ADMIN = "Administrator server";

    /* hints, one command per marker */
    public static final String HINT_CLAIM_A = "Jalankan ";
    public static final String HINT_CLAIM_CMD = "/claim";
    public static final String HINT_CLAIM_B = " untuk mengklaim chunk ini.";
    public static final String HINT_OWN_A = "Kamu dapat ";
    public static final String HINT_TRUST_CMD = "/trust <nama>";
    public static final String HINT_OWN_B = " dan ";
    public static final String HINT_UNCLAIM_CMD = "/unclaim";
    public static final String HINT_UNTRUST_CMD = "/untrust <nama> [scope]";
    public static final String HINT_ADMIN_REMOVE_CMD = "/claim admin remove";
    public static final String COMMAND_HINT = "Perintah: ";
    public static final String TRUST_COMMAND_HINT = "/trust <nama> [scope]";
    public static final String HINT_OWN_C = ".";
    public static final String HINT_NOT_TRUSTED = "Kamu tidak punya izin di klaim ini.";
    public static final String HINT_TRUSTED_FOR_A = "Kamu dipercaya untuk: ";
    public static final String HINT_ADMIN = "Dikelola administrator.";
    public static final String HINT_SYNCING = "Menunggu sinkronisasi\u2026";

    /* footer */
    public static final String FOOT_SELECT = "Tab pilih";
    public static final String FOOT_OPEN = "Enter / Spasi aktifkan";
    public static final String FOOT_HUD = "O  sidebar tanah";
    public static final String FOOT_CLOSE = "Esc  tutup";
    public static final String FOOT_HINT = "KLIK UNTUK PINDAH";
    public static final String FOOTER_WIDE = "Tab pilih  |  Enter / Spasi aktifkan  |  Esc tutup  |  O sidebar tanah";
    public static final String FOOTER_COMPACT = "Tab pilih  |  Enter / Spasi  |  Esc tutup";

    /* Sidebar land summary */
    public static final String HUD_NONE_TRUSTED = "tanpa kepercayaan";
    public static final String HUD_TRUSTED_COUNT = "%d dipercaya";
    public static final String HUD_ACCESS_A = "akses: ";
    public static final String HUD_UNCLAIMED = "tidak diklaim";
    public static final String HUD_ADMIN = "area server";
    public static final String HUD_WILDERNESS = "tidak diklaim";
    public static final String HUD_WAITING = "menunggu data";

    public static final String CLAIM = "Klaim chunk ini";
    public static final String UNCLAIM = "Lepas klaim";
    public static final String REMOVE_ADMIN = "Hapus klaim admin";
    public static final String MANAGE_ACCESS = "Atur akses";
    public static final String ADD_PLAYER = "Tambah pemain";
    public static final String REVOKE = "Cabut akses";
    public static final String REVOKE_SELECTED = "Cabut izin terpilih";
    public static final String REVOKE_ALL = "Cabut semua akses";
    public static final String SAVE_TRUST = "Berikan akses";
    public static final String CANCEL = "Batal";
    public static final String BACK = "Kembali";
    public static final String PREVIOUS = "Sebelumnya";
    public static final String NEXT = "Berikutnya";
    public static final String USERNAME = "Nama pemain";
    public static final String USERNAME_HINT = "Nama Minecraft";
    public static final String SCOPE_HELP = "Pilih izin secara terpisah. Build tidak memberikan containers atau use.";
    public static final String CONFIRM_UNCLAIM = "Lepas klaim ini?";
    public static final String CONFIRM_ADMIN = "Hapus klaim admin ini?";
    public static final String CONFIRM_DETAIL = "Perlindungan chunk dan seluruh akses pemain akan dihapus.";
    public static final String PENDING = "Menunggu hasil dari server...";
    public static final String AWAITING_SNAPSHOT = "Menunggu data terbaru dari server...";
    public static final String TIMEOUT = "Hasil belum diketahui. Permintaan mungkin masih diproses. Tutup lalu buka /menu untuk memeriksa; tidak dikirim ulang otomatis.";
    public static final String STALE = "Lokasi berubah. Menunggu data chunk ini; pilihan sebelumnya dibatalkan.";
    public static final String UNAVAILABLE = "Aksi menu tidak tersedia pada koneksi ini. Gunakan perintah chat.";
    public static final String RESULT_UNKNOWN = "Server mengirim hasil yang tidak dikenali. Buka kembali /menu untuk memeriksa.";
    public static final String ACTION_DENIED = "Server tidak mengizinkan perubahan pada chunk ini.";
    public static final String TARGET_GONE = "Pemain tersebut tidak lagi ada dalam daftar. Pilih lagi dari data terbaru.";
    public static final String NAME_REQUIRED = "Isi nama Minecraft (1-16 huruf, angka, atau garis bawah).";
    public static final String SCOPES_REQUIRED = "Pilih setidaknya satu izin.";
    public static final String MODEL_UNAVAILABLE = "Model tidak tersedia";
    public static final String INVALID_REQUEST = "Permintaan tidak valid. Buka kembali menu untuk memuat data terbaru.";
    public static final String STALE_REQUEST = "Data menu berubah. Periksa data terbaru sebelum mencoba lagi.";
    public static final String SERVER_PENDING = "Server masih memproses permintaan sebelumnya.";
    public static final String RATE_LIMITED = "Terlalu cepat. Tunggu sebentar sebelum mencoba lagi.";
    public static final String ONLINE = "online";
    public static final String OFFLINE = "offline";
    public static final String SELECTED = "dipilih";
    public static final String NOT_SELECTED = "tidak dipilih";
    public static final String FREE_CHUNKS = "chunk gratis";

    /* NusaCore sidebar. Values are labels; player and land values come from real client/server state. */
    public static final String SIDEBAR_PROFILE = "Profil";
    public static final String SIDEBAR_LAND = "Tanah";
    public static final String SIDEBAR_PLAYER = "Pemain";
    public static final String SIDEBAR_STATUS = "Status";
    public static final String SIDEBAR_DETAIL = "Info";
    public static final String SIDEBAR_CLAIMS = "Klaim";
    public static final String SIDEBAR_WAITING = "menunggu posisi";
    public static final String SIDEBAR_LAND_UNAVAILABLE = "tidak tersedia";
    public static final String SIDEBAR_CURRENCY = "Scrip";
    public static final String SIDEBAR_BALANCE = "Saldo Scrip";
    public static final String SIDEBAR_CURRENCY_LOADING = "menunggu data";
    public static final String SIDEBAR_CURRENCY_UNAVAILABLE = "tidak tersedia";
    public static final String SIDEBAR_CURRENCY_TOO_WIDE = "Cek /scrip";
    public static final String SIDEBAR_QUESTS = "Quest";
    public static final String SIDEBAR_QUESTS_EMPTY = "Tidak ada quest aktif";
    public static final String SIDEBAR_QUESTS_LOADING = "Menunggu quest";
    public static final String SIDEBAR_QUESTS_UNAVAILABLE = "Quest tidak tersedia";
    public static final String SIDEBAR_QUEST_PROGRESS = "%s/%s";

    /*
     * Server result keys as the menu shows them. Chat commands keep their own text in MessageText; the menu is
     * Indonesian throughout, so a result never switches language halfway through a sentence on screen.
     */
    private static final java.util.Map<String, String> RESULTS = java.util.Map.ofEntries(
            java.util.Map.entry(Messages.NO_PERMISSION, "Kamu tidak punya izin untuk aksi ini."),
            java.util.Map.entry(Messages.CLAIM_CREATED,
                    "Chunk ini sekarang milikmu. Membuatnya gratis; pajak aset mulai setelah 30 hari pertama."),
            java.util.Map.entry(Messages.CLAIM_ALREADY_OWNED,
                    "Kamu sudah punya klaim. Setiap pemain hanya boleh punya satu chunk."),
            java.util.Map.entry(Messages.CLAIM_ELSEWHERE, "Klaim milikmu ada di %s pada %s."),
            java.util.Map.entry(Messages.CLAIM_CHUNK_TAKEN, "Chunk ini sudah diklaim."),
            java.util.Map.entry(Messages.CLAIM_NOT_CLAIMED, "Chunk ini belum diklaim."),
            java.util.Map.entry(Messages.CLAIM_NOT_OWNER, "Hanya pemilik klaim yang bisa melakukannya."),
            java.util.Map.entry(Messages.CLAIM_UNCLAIM_ARREARS,
                    "Klaim ini masih menunggak %s Scrip pajak. Lunasi lewat /tax sebelum melepas klaim."),
            java.util.Map.entry(Messages.CLAIM_SUSPENDED,
                    "Klaim ini ditangguhkan karena pajak yang belum dibayar. Lunasi lewat /tax dulu."),
            java.util.Map.entry(Messages.CLAIM_REMOVED, "Klaim di chunk ini sudah dilepas."),
            java.util.Map.entry(Messages.CLAIM_ADMIN_REMOVED, "Klaim di chunk ini sudah dihapus."),
            java.util.Map.entry(Messages.CLAIM_STORAGE_UNAVAILABLE, "Penyimpanan klaim tidak tersedia. Tidak ada yang berubah."),
            java.util.Map.entry(Messages.CLAIM_STORAGE_NOT_READY, "Data klaim masih dimuat. Coba lagi sebentar lagi."),
            java.util.Map.entry(Messages.CLAIM_STORAGE_ERROR, "Perubahan gagal disimpan. Tidak ada yang berubah."),
            java.util.Map.entry(Messages.CLAIM_TRUST_ADDED, "Akses pemain sudah diberikan."),
            java.util.Map.entry(Messages.CLAIM_TRUST_ALREADY, "Pemain itu sudah punya izin tersebut di klaim ini."),
            java.util.Map.entry(Messages.CLAIM_TRUST_REMOVED, "Izin pemain sudah dicabut."),
            java.util.Map.entry(Messages.CLAIM_TRUST_NOT_FOUND, "Pemain itu tidak punya izin tersebut di sini."),
            java.util.Map.entry(Messages.CLAIM_TRUST_SELF, "Kamu tidak bisa memberi akses ke dirimu sendiri."),
            java.util.Map.entry(Messages.CLAIM_TRUST_SCOPE, "Izin tidak dikenal. Pilih build, containers, atau use."),
            java.util.Map.entry(Messages.CLAIM_PLAYER_NOT_FOUND, "Pemain bernama %s tidak ditemukan."),
            java.util.Map.entry(Messages.CLAIM_READY_LOADING, "Data klaim masih dimuat. Belum ada yang bisa diubah."),
            java.util.Map.entry(Messages.CLAIM_READY_UNAVAILABLE,
                    "Penyimpanan klaim tidak tersedia di server ini. Tidak ada yang bisa diubah."));

    private ClaimMenuText() { }

    /** Menu text for a server result key, or empty when the menu has no text for it. */
    public static java.util.Optional<String> result(String key, Object... arguments) {
        String template = RESULTS.get(key);
        if (template == null) return java.util.Optional.empty();
        try {
            return java.util.Optional.of(String.format(template, arguments));
        } catch (java.util.IllegalFormatException malformed) {
            return java.util.Optional.empty();
        }
    }

    /** Every result key with menu text, for coverage tests. */
    public static java.util.Set<String> resultKeys() {
        return RESULTS.keySet();
    }

    public static String status(ClaimMenuView.Status status) {
        return switch (status) {
            case UNKNOWN -> "Data belum siap";
            case WILDERNESS -> "Tanah bebas";
            case OWN -> "Tanah milikmu";
            case OTHER -> "Tanah pemain lain";
            case ADMIN -> "Tanah admin";
        };
    }

    public static String statusDetail(ClaimMenuView.Status status) {
        return switch (status) {
            case UNKNOWN -> UNKNOWN_SUB;
            case WILDERNESS -> "Belum ada yang mengklaim chunk ini.";
            case OWN -> "Kamu pemilik chunk ini.";
            case OTHER -> "Kamu tidak bisa membangun di sini kecuali dipercaya.";
            case ADMIN -> "Area server yang dilindungi.";
        };
    }

    /** Stable permission tokens, also used by the chat commands. */
    public static String scope(TrustedPermission scope) {
        return scope.token();
    }

    /** What a trusted player may do, written out for the owner's view of the list. */
    public static String scopeAll() {
        return TrustedPermission.BUILD.token() + ", " + TrustedPermission.CONTAINERS.token() + ", "
                + TrustedPermission.USE.token();
    }

    /** The membership part of the claim allowance, for example "1 / 1". */
    public static String claimSlot(int owned, int allowance) {
        return owned + " / " + allowance;
    }

    /** "chunk 12, -4" as the location row shows it. */
    public static String coordinates(ClaimMenuView view) {
        return "chunk " + view.coordinates();
    }

    /** Vanilla dimensions drop the shared {@code minecraft:} prefix; a modded namespace stays, since it tells worlds apart. */
    public static String dimension(String identifier) {
        return identifier.startsWith("minecraft:") ? identifier.substring("minecraft:".length()) : identifier;
    }
}
