package com.dave.nusacore.core.shop;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ShopCatalogFileTest {
    private static final String DIAMOND = "minecraft:diamond";
    private static final String FIXTURE = """
            {"bulkThreshold":16,"bulkDropPercentPerUnit":2,"bulkFloorPercent":40,"bulkRecoveryPercentPerHour":1,
             "defaultPrice":0,"prices":{"minecraft:diamond":25},"_comment":"approved only","extra":{"keep":true}}
            """;

    @TempDir Path folder;

    @Test
    void priceEditsPersistAcrossReloadAndPreserveTheRestOfTheFile() throws Exception {
        var path = Files.writeString(folder.resolve("shop.json"), FIXTURE);
        var file = ShopCatalogFile.load(path);
        assertTrue(file.save(new ShopCatalog(Map.of(DIAMOND, 30L))));
        assertEquals(30L, ShopCatalogFile.load(path).config().catalog().orElseThrow().price(DIAMOND).orElseThrow());

        assertTrue(file.save(ShopCatalog.empty()));
        var restarted = ShopCatalogFile.load(path);
        assertTrue(restarted.config().complete());
        assertFalse(restarted.config().catalog().orElseThrow().buys(DIAMOND));
        assertTrue(restarted.save(new ShopCatalog(Map.of("minecraft:sponge", 100L))));
        var before = JsonParser.parseString(FIXTURE).getAsJsonObject();
        var after = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        before.remove("prices");
        assertEquals(100, after.remove("prices").getAsJsonObject().get("minecraft:sponge").getAsInt());
        assertEquals(before, after);
        try (var paths = Files.list(folder)) { assertEquals(List.of(path), paths.toList()); }
    }

    @Test
    void anExternalChangeIsNotOverwritten() throws Exception {
        var path = Files.writeString(folder.resolve("shop.json"), FIXTURE);
        var file = ShopCatalogFile.load(path);
        var other = FIXTURE.replace("approved only", "edited outside the game");
        Files.writeString(path, other);
        assertFalse(file.save(ShopCatalog.empty()));
        assertEquals(other, Files.readString(path));
        try (var paths = Files.list(folder)) { assertEquals(List.of(path), paths.toList()); }
    }

    @Test
    void theEditorDoesNotReplaceAnIncompleteOrWildcardConfig() throws Exception {
        var path = Files.writeString(folder.resolve("shop.json"), FIXTURE.replace("\"defaultPrice\":0", "\"defaultPrice\":1"));
        var file = ShopCatalogFile.load(path);
        String original = Files.readString(path);
        assertThrows(IllegalArgumentException.class, () -> file.save(ShopCatalog.empty()));
        assertEquals(original, Files.readString(path));
    }
}
