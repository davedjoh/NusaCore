package com.dave.nusacore.core.message;

import com.dave.nusacore.network.ShopAdminPayload.Result;
import com.dave.nusacore.network.ShopAdminPayload.State;

public final class ShopAdminText {
    public static final String TITLE = "Katalog Penjual";
    public static final String SCOPE = "Berlaku untuk semua NPC Penjual";
    public static final String SEARCH = "Cari nama atau ID item";
    public static final String BUY_LIST = "Barang yang dibeli NPC";
    public static final String UNIT = "Scrip / unit";
    public static final String SCRIP = "Scrip";
    public static final String PREVIOUS = "Sebelumnya";
    public static final String NEXT = "Berikutnya";
    public static final String BACK = "Kembali ke katalog";
    public static final String ADD = "+ Tambah item";
    public static final String ADD_TITLE = "Tambah ke katalog";
    public static final String ADD_HINT = "Pilih item yang sudah disetujui dan belum dibeli NPC.";
    public static final String ADD_EMPTY = "Tidak ada item yang bisa ditambah.";
    public static final String PICK_ANOTHER = "Pilih item lain";
    public static final String ADD_ITEM = "Tambahkan item";
    public static final String ACTIVE_PRICE = "Harga aktif per unit";
    public static final String NEW_PRICE = "Harga baru per unit";
    public static final String BULK = "Harga dasar sebelum potongan bulk.";
    public static final String SAVE = "Simpan harga";
    public static final String REMOVE = "Keluarkan item";
    public static final String CONFIRM = "Keluarkan item ini?";
    public static final String REMOVE_HINT = "Semua NPC Penjual berhenti membeli item ini. Barang pemain tidak ikut terhapus.";
    public static final String REMOVE_YES = "Ya, keluarkan";
    public static final String CANCEL = "Batal";
    public static final String EMPTY = "Katalog kosong. Pilih Tambah item.";
    public static final String NO_MATCH = "Tidak ada item yang cocok. Coba nama atau ID lain.";
    public static final String SELECT = "Pilih barang";
    public static final String SELECT_HINT = "Pilih item untuk melihat harga aktif.";
    public static final String SAVE_HINT = "Harga baru berlaku setelah kamu simpan.";
    public static final String REMOVE_ONLY = "Item ini hanya bisa dikeluarkan dari katalog.";
    public static final String PRICE_ERROR = "Gunakan angka bulat 1 sampai 1.000.000.000.";
    public static final String SAVING = "Menyimpan perubahan…";
    public static final String TIMEOUT = "Belum ada jawaban. Buka ulang /shop admin untuk cek.";
    public static final String WINDOW = "Perbesar jendela untuk membuka katalog.";
    public static final String UPDATED = "Katalog berubah. Periksa harga aktif sebelum menyimpan.";
    public static final String PRICE_SAVED = "%s: harga baru %s Scrip/unit.";
    public static final String ITEM_ADDED = "%s ditambahkan: %s Scrip/unit.";
    public static final String ITEM_REMOVED = "%s dikeluarkan dari katalog.";

    public static String state(State state) {
        return switch (state) {
            case READY -> SAVE_HINT;
            case LOADING -> "Memuat harga katalog…";
            case UNAVAILABLE -> "Penyimpanan katalog tidak tersedia. Coba buka ulang nanti.";
            case NOT_CONFIGURED -> "Katalog belum diatur di config/nusacore-shop.json.";
            case UNSUPPORTED_CONFIG -> "Editor butuh katalog dengan ID valid dan defaultPrice 0.";
            case FILE_CHANGED -> "File harga diubah di luar editor. Mulai ulang server sebelum menyimpan lagi.";
            case DENIED -> "Kamu tidak punya izin untuk mengubah katalog.";
        };
    }

    public static String result(Result result) {
        return switch (result) {
            case OPEN, SYNC, SAVED -> SAVE_HINT;
            case UNCHANGED -> "Harga belum berubah.";
            case INVALID -> "Perubahan tidak valid. Periksa harga dan isi katalog.";
            case NOT_APPROVED -> "Item ini tidak bisa diberi harga lewat editor.";
            case ALREADY_PRICED -> "Item sudah ada. Pilih item di katalog untuk mengubah harga.";
            case NOT_PRICED -> "Item sudah tidak ada di katalog.";
            case STALE -> UPDATED;
            case BUSY -> "Admin lain sedang menyimpan. Tunggu sebentar, lalu cek harga aktif.";
            case WRITE_FAILED -> "Gagal menyimpan. Katalog tidak berubah. Coba lagi.";
        };
    }

    private ShopAdminText() { }
}
