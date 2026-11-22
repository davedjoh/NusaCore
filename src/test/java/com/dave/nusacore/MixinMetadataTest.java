package com.dave.nusacore;

import com.google.gson.JsonArray;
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
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The packaged mixin wiring, read from the built jar rather than from the source tree.
 *
 * <p>Mixins are the part of protection that a Minecraft update breaks silently: a wrong target either fails the
 * whole mod (with {@code required} and {@code defaultRequire}) or, worse, applies to nothing. These checks confirm
 * that the jar really carries the config, that every configured mixin class is present, that every mixin class in the
 * jar is configured, and that each one declares a Minecraft target.
 *
 * <p>They do not prove the injections apply at runtime; that needs a launched game. The README records it as an open
 * live-test item.
 */
class MixinMetadataTest {
    private static final String CONFIG = "nusacore.mixins.json";
    private static final String MIXIN_PACKAGE = "com/dave/nusacore/mixin/";

    @Test
    void theJarDeclaresTheMixinConfigAndTheConfigIsStrict() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            JsonObject metadata = metadata(jar);
            JsonArray mixins = metadata.getAsJsonArray("mixins");
            assertNotNull(mixins, "fabric.mod.json must declare the mixin config");
            assertEquals(List.of(CONFIG), strings(mixins));

            JsonObject config = config(jar);
            assertTrue(config.get("required").getAsBoolean(),
                    "a missing mixin must stop the server instead of silently disabling protection");
            assertEquals("com.dave.nusacore.mixin", config.get("package").getAsString());
            assertEquals("JAVA_21", config.get("compatibilityLevel").getAsString());
            assertEquals(1, config.getAsJsonObject("injectors").get("defaultRequire").getAsInt(),
                    "every injection must be required, so a renamed target fails loudly");
        }
    }

    @Test
    void everyConfiguredMixinIsPackagedAndEveryPackagedMixinIsConfigured() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            Set<String> configured = new TreeSet<>(strings(config(jar).getAsJsonArray("mixins")));
            Set<String> packaged = new TreeSet<>();
            jar.stream()
                    .filter(entry -> entry.getName().startsWith(MIXIN_PACKAGE))
                    .filter(entry -> entry.getName().endsWith(".class"))
                    .filter(entry -> !entry.getName().contains("$"))
                    .forEach(entry -> packaged.add(entry.getName()
                            .substring(MIXIN_PACKAGE.length(), entry.getName().length() - ".class".length())));

            assertEquals(configured, packaged,
                    "the config and the jar must list exactly the same mixin classes");
            assertFalse(configured.isEmpty(), "this slice ships protection mixins");

            for (String mixin : configured) {
                assertNotNull(jar.getEntry(MIXIN_PACKAGE + mixin + ".class"),
                        "configured mixin is missing from the jar: " + mixin);
            }
        }
    }

    @Test
    void everyMixinTargetsAMinecraftClassAndNoTwoShareOne() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            List<String> configured = strings(config(jar).getAsJsonArray("mixins"));
            Set<String> targets = new LinkedHashSet<>();
            for (String mixin : configured) {
                List<String> declared = targetsOf(jar, MIXIN_PACKAGE + mixin + ".class");
                assertFalse(declared.isEmpty(),
                        () -> "mixin " + mixin + " declares no @Mixin target, so it would apply to nothing");
                for (String target : declared) {
                    assertTrue(target.startsWith("net/minecraft/"),
                            () -> "mixin " + mixin + " targets a non-Minecraft class: " + target);
                    assertTrue(targets.add(target),
                            () -> "two mixins target the same class, which makes the second silently redundant: "
                                    + target);
                }
            }
            assertEquals(configured.size(), targets.size(),
                    "each mixin covers its own class so a broken target is easy to trace");
        }
    }

    private static JsonObject metadata(ZipFile jar) throws Exception {
        return readJson(jar, "fabric.mod.json");
    }

    private static JsonObject config(ZipFile jar) throws Exception {
        return readJson(jar, CONFIG);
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


