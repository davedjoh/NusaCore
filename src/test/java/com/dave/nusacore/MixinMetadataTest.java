package com.dave.nusacore;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The packaged mixin wiring, read from the built jar rather than from the source tree.
 *
 * <p>Mixins are the part of protection that a Minecraft update breaks silently: a wrong target either fails the whole
 * mod (with {@code required} and {@code defaultRequire}) or, worse, applies to nothing. These checks confirm that the
 * jar really carries both configs, that every configured mixin class is present, that every mixin class in the jar is
 * configured in exactly one config, and that each one declares a target.
 *
 * <p>There are three configs with deliberately opposite strictness:
 * <ul>
 *   <li>{@code nusacore.mixins.json} targets Minecraft itself. It is {@code required} with {@code defaultRequire 1}, so
 *       a renamed Minecraft method stops the server instead of quietly dropping protection.</li>
 *   <li>{@code nusacore.icys.mixins.json} targets a third-party mod that is only suggested, not required. It is
 *       {@code required false} with {@code defaultRequire 0}, so an update to that mod costs the fee and never the
 *       server.</li>
 *   <li>{@code nusacore.fishing.mixins.json} targets Fishing Real for the same reason: the ordering patch it carries is
 *       worth having when that mod is installed and worthless when it is not.</li>
 * </ul>
 *
 * <p>They do not prove the injections apply at runtime; that needs a launched game. The README records it as an open
 * live-test item.
 */
class MixinMetadataTest {
    private static final String CONFIG = "nusacore.mixins.json";
    private static final String OPTIONAL_CONFIG = "nusacore.icys.mixins.json";
    private static final String FISHING_CONFIG = "nusacore.fishing.mixins.json";
    private static final List<String> OPTIONAL_CONFIGS = List.of(OPTIONAL_CONFIG, FISHING_CONFIG);
    private static final String MIXIN_PACKAGE = "com/dave/nusacore/mixin/";

    /** Every config the jar declares, mapped to whether it is strict. */
    private static Map<String, Boolean> declaredConfigs(ZipFile jar) throws Exception {
        JsonArray mixins = metadata(jar).getAsJsonArray("mixins");
        assertNotNull(mixins, "fabric.mod.json must declare the mixin configs");
        Map<String, Boolean> configs = new TreeMap<>();
        for (JsonElement element : mixins) {
            if (element.isJsonPrimitive()) {
                configs.put(element.getAsString(), true);
                continue;
            }
            JsonObject entry = element.getAsJsonObject();
            configs.put(entry.get("config").getAsString(), false);
        }
        return configs;
    }

    @Test
    void theJarDeclaresBothConfigsAndEachHasTheRightStrictness() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            Map<String, Boolean> declared = declaredConfigs(jar);
            assertEquals(Set.of(CONFIG, OPTIONAL_CONFIG, FISHING_CONFIG), declared.keySet());

            JsonObject required = readJson(jar, CONFIG);
            assertTrue(required.get("required").getAsBoolean(),
                    "a missing Minecraft mixin must stop the server instead of silently disabling protection");
            assertEquals("com.dave.nusacore.mixin", required.get("package").getAsString());
            assertEquals("JAVA_21", required.get("compatibilityLevel").getAsString());
            assertEquals(1, required.getAsJsonObject("injectors").get("defaultRequire").getAsInt(),
                    "every Minecraft injection must be required, so a renamed target fails loudly");

            for (String name : OPTIONAL_CONFIGS) {
                JsonObject optional = readJson(jar, name);
                assertFalse(optional.get("required").getAsBoolean(),
                        "an absent third-party mod must not stop the server: " + name);
                assertEquals(0, optional.getAsJsonObject("injectors").get("defaultRequire").getAsInt(),
                        "a changed third-party method must cost the feature, not the game: " + name);
                assertEquals("com.dave.nusacore.mixin", optional.get("package").getAsString());
            }
        }
    }

    @Test
    void everyConfiguredMixinIsPackagedAndEveryPackagedMixinIsConfiguredExactlyOnce() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            Set<String> configured = new TreeSet<>();
            configured.addAll(strings(readJson(jar, CONFIG).getAsJsonArray("mixins")));
            for (String name : OPTIONAL_CONFIGS) {
                List<String> optional = strings(readJson(jar, name).getAsJsonArray("mixins"));
                assertFalse(optional.isEmpty(), () -> name + " lists no mixins");
                for (String mixin : optional) {
                    assertTrue(configured.add(mixin), "mixin " + mixin + " is listed in two configs");
                }
            }

            Set<String> packaged = new TreeSet<>();
            jar.stream()
                    .filter(entry -> entry.getName().startsWith(MIXIN_PACKAGE))
                    .filter(entry -> entry.getName().endsWith(".class"))
                    .filter(entry -> !entry.getName().contains("$"))
                    .forEach(entry -> packaged.add(entry.getName()
                            .substring(MIXIN_PACKAGE.length(), entry.getName().length() - ".class".length())));

            assertEquals(configured, packaged,
                    "the configs and the jar must list exactly the same mixin classes");
            assertFalse(configured.isEmpty(), "this slice ships protection mixins");
        }
    }

    @Test
    void minecraftMixinsTargetMinecraftAndTheOptionalOneTargetsItsOwnMod() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            Set<String> targets = new LinkedHashSet<>();
            List<String> required = strings(readJson(jar, CONFIG).getAsJsonArray("mixins"));
            for (String mixin : required) {
                List<String> declared = targetsOf(jar, MIXIN_PACKAGE + mixin + ".class");
                assertFalse(declared.isEmpty(),
                        () -> "mixin " + mixin + " declares no @Mixin target, so it would apply to nothing");
                for (String target : declared) {
                    assertTrue(target.startsWith("net/minecraft/"),
                            () -> "a required mixin must target Minecraft, but " + mixin + " targets " + target);
                    assertTrue(targets.add(target),
                            () -> "two mixins target the same class, which makes the second silently redundant: "
                                    + target);
                }
            }

            List<String> optional = new ArrayList<>();
            for (String name : OPTIONAL_CONFIGS) {
                optional.addAll(strings(readJson(jar, name).getAsJsonArray("mixins")));
            }
            for (String mixin : optional) {
                List<String> declared = targetsOf(jar, MIXIN_PACKAGE + mixin + ".class");
                assertFalse(declared.isEmpty(),
                        () -> "mixin " + mixin + " declares no @Mixin target, so it would apply to nothing");
                for (String target : declared) {
                    assertFalse(target.startsWith("net/minecraft/"),
                            () -> "an optional mixin must target the mod it integrates with, but " + mixin
                                    + " targets " + target);
                    assertTrue(targets.add(target),
                            () -> "two mixins target the same class: " + target);
                }
            }
        }
    }

    private static JsonObject metadata(ZipFile jar) throws Exception {
        return readJson(jar, "fabric.mod.json");
    }

    private static JsonObject readJson(ZipFile jar, String name) throws Exception {
        ZipEntry entry = jar.getEntry(name);
        assertNotNull(entry, name + " is missing from the jar");
        try (InputStream stream = jar.getInputStream(entry);
                InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>();
        array.forEach(element -> values.add(element.getAsString()));
        return values;
    }

    /**
     * The classes named by a mixin's {@code @Mixin} annotation.
     *
     * <p>Mixin's annotation has class-file retention, so it cannot be read by reflection; it is read from the packaged
     * bytecode with ASM instead.
     */
    private static List<String> targetsOf(ZipFile jar, String entryName) throws Exception {
        ZipEntry entry = jar.getEntry(entryName);
        assertNotNull(entry, entryName + " is missing from the jar");
        List<String> targets = new ArrayList<>();
        try (InputStream stream = jar.getInputStream(entry)) {
            ClassReader reader = new ClassReader(stream.readAllBytes());
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                        return null;
                    }
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitArray(String name) {
                            if (!"value".equals(name) && !"targets".equals(name)) {
                                return null;
                            }
                            boolean stringTargets = "targets".equals(name);
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(String ignored, Object value) {
                                    if (value instanceof Type type) {
                                        targets.add(type.getInternalName());
                                    } else if (stringTargets && value instanceof String text) {
                                        targets.add(text.replace('.', '/'));
                                    }
                                }
                            };
                        }

                        @Override
                        public void visit(String name, Object value) {
                            if ("targets".equals(name) && value instanceof String text) {
                                targets.add(text.replace('.', '/'));
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return targets;
    }
}
