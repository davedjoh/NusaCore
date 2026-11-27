package com.dave.nusacore;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BootstrapMetadataTest {
    @Test
    void packagedMetadataDeclaresClientAndServerEntrypoints() throws Exception {
        try (var jar = new ZipFile(System.getProperty("nusacore.jar"))) {
            JsonObject metadata;
            try (var reader = new InputStreamReader(jar.getInputStream(jar.getEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
                metadata = JsonParser.parseReader(reader).getAsJsonObject();
            }
            assertEquals("nusacore", metadata.get("id").getAsString());
            assertEquals("NusaCore", metadata.get("name").getAsString());
            assertEquals(System.getProperty("nusacore.version"), metadata.get("version").getAsString());
            assertEquals("*", metadata.get("environment").getAsString());
            var entrypoints = metadata.getAsJsonObject("entrypoints");
            assertEquals(3, entrypoints.size());
            assertEquals("com.dave.nusacore.NusaCoreCommon", entrypoints.getAsJsonArray("main").get(0).getAsString(),
                    "the common entrypoint registers items on both sides");
            assertEquals("com.dave.nusacore.NusaCore", entrypoints.getAsJsonArray("server").get(0).getAsString());
            assertEquals("com.dave.nusacore.client.NusaCoreClient", entrypoints.getAsJsonArray("client").get(0).getAsString());
            assertTrue(DedicatedServerModInitializer.class.isAssignableFrom(NusaCore.class));
            assertNotNull(jar.getEntry("com/dave/nusacore/NusaCore.class"));
            assertNotNull(jar.getEntry("com/dave/nusacore/client/NusaCoreClient.class"));
            assertEquals("1.21.1", metadata.getAsJsonObject("depends").get("minecraft").getAsString());
            assertEquals(">=21", metadata.getAsJsonObject("depends").get("java").getAsString());
            assertEquals(List.of("nusacore.mixins.json"),
                    metadata.getAsJsonArray("mixins").asList().stream()
                            .filter(com.google.gson.JsonElement::isJsonPrimitive)
                            .map(com.google.gson.JsonElement::getAsString)
                            .toList(),
                    "the claim protection mixins are declared, and only they are strict");
            assertNotNull(jar.getEntry("nusacore.mixins.json"), "the declared mixin config is packaged");
            var optionalMixins = metadata.getAsJsonArray("mixins").asList().stream()
                    .filter(com.google.gson.JsonElement::isJsonObject)
                    .map(com.google.gson.JsonElement::getAsJsonObject)
                    .map(entry -> entry.get("config").getAsString())
                    .toList();
            assertEquals(List.of("nusacore.icys.mixins.json", "nusacore.fishing.mixins.json"), optionalMixins,
                    "a third-party integration is declared as an optional config, not a required one");
            assertNotNull(jar.getEntry("nusacore.icys.mixins.json"), "the optional mixin config is packaged");
            assertNotNull(jar.getEntry("nusacore.fishing.mixins.json"),
                    "the Fishing Real ordering patch is packaged as an optional config");
            assertFalse(metadata.getAsJsonObject("depends").has("voxy"));
            assertFalse(metadata.getAsJsonObject("depends").has("voxyserver"));
            var nested = metadata.getAsJsonArray("jars");
            List<String> nestedFiles = new ArrayList<>();
            nested.forEach(element -> nestedFiles.add(element.getAsJsonObject().get("file").getAsString()));
            assertEquals(3, nestedFiles.size(), () -> "nested jars changed: " + nestedFiles);
            String permissions = nestedFiles.stream()
                    .filter(file -> file.endsWith("fabric-permissions-api-" + System.getProperty("nusacore.permissions.version") + ".jar"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the permissions api jar is no longer nested"));
            String owo = nestedFiles.stream()
                    .filter(file -> file.contains("owo-lib"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError(
                            "owo-lib must ship inside the jar: the sidebar compiles against it, so a player without it"
                                    + " would crash on the HUD render path"));
            String sqlite = nestedFiles.stream()
                    .filter(file -> file.contains("sqlite-jdbc"))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("the sqlite driver jar is not nested"));
            for (String file : nestedFiles) {
                assertNotNull(jar.getEntry(file), () -> "declared nested jar is missing from the archive: " + file);
            }
            assertTrue(sqlite.endsWith("sqlite-jdbc-" + System.getProperty("nusacore.sqlite.version") + ".jar"));
            assertTrue(jar.stream().noneMatch(e -> e.getName().contains("voxy") || e.getName().contains("sodium")));
        }
    }

    @Test
    void initializerDoesNotNeedGameState() {
        assertDoesNotThrow(() -> new NusaCore().onInitializeServer());
    }

    @Test
    void permissionApiIsDeclaredAsADependencyBecauseCodeCallsIt() throws Exception {
        try (var jar = new ZipFile(System.getProperty("nusacore.jar"))) {
            JsonObject metadata;
            try (var reader = new InputStreamReader(jar.getInputStream(jar.getEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
                metadata = JsonParser.parseReader(reader).getAsJsonObject();
            }
            var depends = metadata.getAsJsonObject("depends");
            assertEquals("*", depends.get("fabric-permissions-api-v0").getAsString());
            assertTrue(depends.has("fabric-api"));
        }
    }

    @Test
    void clientInitializerStaysOutOfServerPackages() throws Exception {
        assertTrue(ClientModInitializer.class.isAssignableFrom(
                Class.forName("com.dave.nusacore.client.NusaCoreClient")));
        try (var jar = new ZipFile(System.getProperty("nusacore.jar"))) {
            List<String> clientEntries = new ArrayList<>();
            jar.stream()
                    .filter(entry -> entry.getName().endsWith(".class"))
                    .filter(entry -> entry.getName().startsWith("com/dave/nusacore/client/"))
                    .forEach(entry -> clientEntries.add(entry.getName()));
            assertEquals(0, clientEntries.stream().filter(name -> name.contains("/server/")).count(),
                     "the client source set must not ship server classes: " + clientEntries);
            assertTrue(clientEntries.contains("com/dave/nusacore/client/NusaCoreClient.class"), clientEntries.toString());
            assertTrue(clientEntries.contains("com/dave/nusacore/client/ClaimMenuClient.class"), clientEntries.toString());
            assertTrue(clientEntries.contains("com/dave/nusacore/client/ClaimMenuScreen.class"), clientEntries.toString());
            assertTrue(clientEntries.contains("com/dave/nusacore/client/NusaSidebarRenderer.class"), clientEntries.toString());
            assertNotNull(jar.getEntry("com/dave/nusacore/server/spawn/LobbyCommand.class"));
            assertNotNull(jar.getEntry("com/dave/nusacore/core/spawn/LobbyService.class"));
        }
    }
}

