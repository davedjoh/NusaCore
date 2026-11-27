package com.dave.nusacore.core.message;

import com.dave.nusacore.network.ShopActionResultPayload;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Everything the shop screen says, in Indonesian, in one place.
 *
 * <p>The chat catalog ({@link MessageText}) stays English, because commands answer there. The screen is Indonesian
 * throughout — the same rule the claim menu follows — so a sale result that arrives while the screen is open is
 * rendered through {@link #result} instead of being printed in the chat's language halfway down an Indonesian panel.
 *
 * <p>No string here is built from a player's name or an amount the client calculated: every number in a sentence came
 * from the server in a snapshot, a preview or a result.
 */
public final class ShopMenuText {
    public static final String TITLE = "Penjual";
    public static final String SUBTITLE = "Taruh barang di kotak, harganya muncul di bawah";

    /* rail */
    public static final String KINDS = "%s jenis dibeli";
    /** Shown instead of the count when the shop pays for every item. */
    public static final String KINDS_ALL = "semua barang dibeli";
    public static final String HOW_TITLE = "CARA JUAL";
    public static final String HOW_CLICK = "Klik barang di tas untuk memasukkannya.";
    public static final String HOW_SHIFT = "Shift + klik: semua tumpuk sejenis.";
    public static final String HOW_BACK = "Klik di kotak untuk mengembalikannya.";
    public static final String RULE = "Harga turun %s%% per unit di atas %s, pulih %s%% sejam.";
    public static final String RULE_UNKNOWN = "Harga turun kalau satu jenis dijual terlalu banyak sekaligus.";

    /* grids */
    public static final String STAGING = "Kotak jual";
    public static final String STAGING_COUNT = "%s jenis · %s slot";
    public static final String BAG = "Tas kamu";
    public static final String BAG_COUNT = "%s slot";
    public static final String EMPTY_STAGING = "Klik barang di tas untuk memasukkannya.";

    /* action strip */
    public static final String SUMMARY = "%s jenis di kotak";
    public static final String TOTAL_LABEL = "dapat";
    public static final String TOTAL = "%s Scrip";
    public static final String COMPUTING = "menghitung…";
    public static final String CLEAR = "Kosongkan";
    public static final String SELL = "Jual semua";
    public static final String SELL_EMPTY = "Kotak kosong";
    public static final String PENALTY_NOTE = "%s ×%s kena potongan %s%% (di atas %s unit)";

    /* tooltips and refusals */
    public static final String TOOLTIP_BUY = "Dibeli %s Scrip/unit";
    public static final String TOOLTIP_NOT_BUY = "Penjual tidak membeli ini";
    public static final String TOOLTIP_STAGED = "Di kotak: %s → %s Scrip";
    public static final String TOOLTIP_WORTHLESS = "Nilai terlalu kecil — jual lebih banyak";
    public static final String TOOLTIP_CLICK = "Klik: masukkan satu tumpuk";
    public static final String TOOLTIP_SHIFT = "Shift + klik: semua tumpuk sejenis";
    public static final String TOOLTIP_BACK = "Klik: kembalikan ke tas";
    public static final String FULL = "Kotak penuh (%s jenis). Kosongkan dulu atau jual isinya.";

    /* states */
    public static final String SYNCED = "Tersinkron";
    public static final String WAITING = "menunggu";
    public static final String FOOTER = "Klik / shift-klik untuk memindah · Esc tutup";
    public static final String FOOTER_COMPACT = "Esc tutup";
    public static final String BALANCE = "%s Scrip";
    public static final String CLOSE = "Tutup";

    /*
     * Result keys as the screen shows them. The same keys arrive for a sale, a preview refusal and a screen that went
     * stale, so one table covers every sentence the panel can produce.
     */
    private static final Map<String, String> RESULTS = Map.ofEntries(
            Map.entry(Messages.SHOP_SOLD, "Terjual %s × %s, dapat %s Scrip. Saldo: %s Scrip."),
            Map.entry(Messages.SHOP_SOLD_BATCH,
                    "Terjual %s jenis (%s unit), dapat %s Scrip. Saldo: %s Scrip."),
            Map.entry(Messages.SHOP_SOLD_BATCH_PARTIAL,
                    "%s jenis terjual, dapat %s Scrip. %s jenis tidak bisa dijual."),
            Map.entry(Messages.SHOP_NOTHING_TO_SELL, "Kamu tidak membawa %s lagi."),
            Map.entry(Messages.SHOP_TOO_SMALL, "Nilai penjualan ini di bawah 1 Scrip. Jual lebih banyak sekaligus."),
            Map.entry(Messages.SHOP_ITEM_NOT_BUYABLE, "Penjual tidak membeli %s."),
            Map.entry(Messages.SHOP_NOT_CONFIGURED, "Toko belum diatur di server ini."),
            Map.entry(Messages.SHOP_NOT_READY, "Harga toko belum siap. Coba lagi sebentar lagi."),
            Map.entry(Messages.SHOP_STORAGE_ERROR, "Penjualan gagal disimpan. Tidak ada yang berubah."),
            Map.entry(Messages.SHOP_STORAGE_LOADING, "Data toko masih dimuat. Coba lagi sebentar lagi."),
            Map.entry(Messages.SHOP_STORAGE_UNAVAILABLE, "Penyimpanan toko tidak tersedia. Tidak ada yang berubah."),
            Map.entry(Messages.SHOP_SALE_UNKNOWN,
                    "Hasil penjualan belum pasti. Cek /scrip sebelum mencoba lagi."),
            Map.entry(Messages.SHOP_LIMIT, "Satu penjualan paling banyak %s unit per jenis."),
            Map.entry(Messages.NO_PERMISSION, "Kamu tidak punya izin untuk menjual di sini."),
            Map.entry(Messages.SHOP_MENU_NOT_CONFIGURED, "Toko belum diatur di server ini."),
            Map.entry(Messages.SHOP_MENU_NOT_READY, "Harga toko belum siap. Coba lagi sebentar lagi."),
            Map.entry(Messages.SHOP_MENU_EMPTY, "Toko ini belum membeli apa pun."),
            Map.entry(ShopActionResultPayload.INVALID_REQUEST, "Permintaan tidak valid. Buka ulang penjual."),
            Map.entry(ShopActionResultPayload.STALE_MENU, "Data toko berubah. Coba lagi."),
            Map.entry(ShopActionResultPayload.PENDING, "Penjualan sebelumnya masih diproses."));

    private ShopMenuText() { }

    /** Screen text for a result key, or empty when the panel has no sentence for it. */
    public static Optional<String> result(String key, Object... arguments) {
        String template = RESULTS.get(key);
        if (template == null) return Optional.empty();
        try {
            return Optional.of(String.format(template, arguments));
        } catch (java.util.IllegalFormatException malformed) {
            return Optional.empty();
        }
    }

    /** Every result key the panel can render, for coverage tests. */
    public static Set<String> resultKeys() {
        return RESULTS.keySet();
    }

    /** The bulk rule as one sentence, or the ruleless version when the server sent no numbers. */
    public static String rule(int dropPercent, int threshold, int recoveryPercent) {
        if (dropPercent < 1 || threshold < 1) return RULE_UNKNOWN;
        return String.format(RULE, dropPercent, threshold, recoveryPercent);
    }
}
