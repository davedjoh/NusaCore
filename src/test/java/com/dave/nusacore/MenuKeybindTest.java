package com.dave.nusacore;

import com.dave.nusacore.network.ClaimMenuProtocol;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The contract behind the menu keybind, checked against the packaged jar.
 *
 * <p>The keybind cannot be exercised without a client, so what is checked here is everything that would break it
 * silently: the command name it runs, and the two translations the controls screen needs. A missing translation is not a
 * crash — it shows a raw {@code key.nusacore.menu} in the options screen, which a player reads as a broken mod, so it is
 * worth a test rather than a manual look.
 */
class MenuKeybindTest {
    private static final String EN = "assets/nusacore/lang/en_us.json";
    private static final String ID = "assets/nusacore/lang/id_id.json";
    private static final String KEY = "key.nusacore.menu";
    private static final String CATEGORY = "key.categories.nusacore.main";

    @Test
    void theKeybindRunsTheCommandTheServerRegisters() {
        assertEquals("menu", ClaimMenuProtocol.MENU_COMMAND,
                "the keybind and the server must name the same command, and a rename would otherwise be silent");
    }

    @Test
    void bothLanguagesNameTheKeybindAndItsCategory() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            for (String file : new String[] {EN, ID}) {
                JsonObject lang = read(jar, file);
                assertTrue(lang.has(KEY), file + " is missing " + KEY + ", so the controls screen shows the raw key");
                assertFalse(lang.get(KEY).getAsString().isBlank(), file + " has an empty name for " + KEY);
                assertTrue(lang.has(CATEGORY), file + " is missing " + CATEGORY);
            }
        }
    }

    @Test
    void theTwoLanguagesDefineTheSameKeys() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            Set<String> english = keys(read(jar, EN));
            Set<String> indonesian = keys(read(jar, ID));
            assertEquals(english, indonesian,
                    "a key present in one language and missing in the other shows as a raw key for that locale");
        }
    }

    private static JsonObject read(ZipFile jar, String name) throws Exception {
        ZipEntry entry = jar.getEntry(name);
        assertNotNull(entry, name + " is missing from the jar");
        try (InputStream stream = jar.getInputStream(entry);
                InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static Set<String> keys(JsonObject lang) {
        Set<String> names = new TreeSet<>();
        lang.keySet().forEach(names::add);
        return names;
    }
}
