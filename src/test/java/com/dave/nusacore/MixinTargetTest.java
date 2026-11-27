package com.dave.nusacore;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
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
 * Static verification that every mixin injection names a member that really exists on its 1.21.1 target.
 *
 * <p>A mixin with a stale method name is the failure mode that a compile cannot catch: the mixin class compiles,
 * the config loads, and the injection either fails the server (with {@code defaultRequire}) or silently does nothing
 * on a target whose name changed. This test reads the packaged mixin bytecode, resolves each target class from the
 * Minecraft classes on the test classpath, and asserts that every injected or shadowed name is present.
 *
 * <p>It is not a runtime test: it does not prove the injection applies, only that the named member exists. The README
 * records the runtime check as an open live-test item.
 *
 * <p>All three configs are read. {@code nusacore.mixins.json} must resolve its targets on the Minecraft classpath;
 * {@code nusacore.icys.mixins.json} and {@code nusacore.fishing.mixins.json} target other mods' classes, so their
 * target names and optional flags are checked but their members cannot be, and the configs must stay optional so a
 * server without those mods still starts.
 */
class MixinTargetTest {
    private static final String CONFIG = "nusacore.mixins.json";
    /**
     * The icy-slip horse patch. It is optional on purpose: its target lives in the Icy's mods' own classes, so a
     * server that does not have them must still start. {@link #everyMixinConfigKeepsItsDeclaredStrictness()} pins that.
     */
    private static final String OPTIONAL_CONFIG = "nusacore.icys.mixins.json";
    /** The Fishing Real ordering patch, optional for the same reason. */
    private static final String FISHING_CONFIG = "nusacore.fishing.mixins.json";
    private static final String MIXIN_PACKAGE = "com/dave/nusacore/mixin/";

    @Test
    void everyInjectionAndShadowNamesARealMemberOnItsTarget() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            assertMixinTargets(jar, CONFIG, config(jar, CONFIG), true);
            // The optional configs target other mods' classes, which this classpath does not carry; only the target
            // names can be checked here, not the members they inject into.
            assertMixinTargets(jar, OPTIONAL_CONFIG, config(jar, OPTIONAL_CONFIG), false);
            assertMixinTargets(jar, FISHING_CONFIG, config(jar, FISHING_CONFIG), false);
        }
    }

    private static void assertMixinTargets(ZipFile jar, String configName, JsonObject config,
            boolean targetsOnClasspath) throws Exception {
        List<String> mixins = strings(config.getAsJsonArray("mixins"));
        assertFalse(mixins.isEmpty(), () -> configName + " lists no mixins");

        for (String mixin : mixins) {
            MixinSource source = readMixin(jar, MIXIN_PACKAGE + mixin + ".class");
            assertEquals(1, source.targets().size(), () -> mixin + " should target exactly one class");
            String target = source.targets().iterator().next();
            if (!targetPresent(target)) {
                assertFalse(targetsOnClasspath,
                        () -> mixin + " targets " + target + ", which is not on the test classpath");
                continue;
            }

            Set<String> methods = methodsOf(target);
            Set<String> fields = fieldsOf(target);
            assertFalse(methods.isEmpty(), () -> "could not read any method of " + target);

            for (String injected : source.injectedMethods()) {
                assertTrue(methods.contains(injected),
                        () -> mixin + " injects into " + target + "#" + injected
                                + ", which does not exist in this Minecraft version");
            }
            for (String shadowMethod : source.shadowMethods()) {
                assertTrue(methods.contains(shadowMethod),
                        () -> mixin + " shadows " + target + "#" + shadowMethod + ", which does not exist");
            }
            for (String shadowField : source.shadowFields()) {
                assertTrue(fields.contains(shadowField),
                        () -> mixin + " shadows field " + target + "." + shadowField + ", which does not exist");
            }
        }
    }

    @Test
    void everyMixinConfigKeepsItsDeclaredStrictness() throws Exception {
        try (ZipFile jar = new ZipFile(System.getProperty("nusacore.devjar"))) {
            JsonObject strict = config(jar, CONFIG);
            assertEquals("JAVA_21", strict.get("compatibilityLevel").getAsString());
            assertTrue(strict.get("required").getAsBoolean());
            assertEquals(1, strict.getAsJsonObject("injectors").get("defaultRequire").getAsInt());

            JsonObject optional = config(jar, OPTIONAL_CONFIG);
            assertEquals("JAVA_21", optional.get("compatibilityLevel").getAsString());
            assertFalse(optional.get("required").getAsBoolean(),
                    OPTIONAL_CONFIG + " must stay optional so a server without its target still starts");

            JsonObject fishing = config(jar, FISHING_CONFIG);
            assertEquals("JAVA_21", fishing.get("compatibilityLevel").getAsString());
            assertFalse(fishing.get("required").getAsBoolean(),
                    FISHING_CONFIG + " must stay optional so a server without Fishing Real still starts");
        }
    }

    private static JsonObject config(ZipFile jar, String name) throws Exception {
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

    private static Set<String> methodsOf(String internalName) throws Exception {
        byte[] bytes = classBytes(internalName);
        Set<String> names = new TreeSet<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                    String[] exceptions) {
                names.add(name);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return names;
    }

    private static Set<String> fieldsOf(String internalName) throws Exception {
        byte[] bytes = classBytes(internalName);
        Set<String> names = new TreeSet<>();
        new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public FieldVisitor visitField(int access, String name, String descriptor, String signature,
                    Object value) {
                names.add(name);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return names;
    }

    private static byte[] classBytes(String internalName) throws Exception {
        try (InputStream stream = MixinTargetTest.class.getClassLoader()
                .getResourceAsStream(internalName + ".class")) {
            assertNotNull(stream, "target class is not on the test classpath: " + internalName);
            return stream.readAllBytes();
        }
    }

    private static boolean targetPresent(String internalName) {
        return MixinTargetTest.class.getClassLoader().getResource(internalName + ".class") != null;
    }

    /** The annotation names read from one mixin class. */
    private record MixinSource(Set<String> targets, Set<String> injectedMethods, Set<String> shadowMethods,
            Set<String> shadowFields) {
    }

    private static MixinSource readMixin(ZipFile jar, String entryName) throws Exception {
        ZipEntry entry = jar.getEntry(entryName);
        assertNotNull(entry, entryName + " is missing from the jar");
        Set<String> targets = new LinkedHashSet<>();
        Set<String> injected = new TreeSet<>();
        Set<String> shadowMethods = new TreeSet<>();
        Set<String> shadowFields = new TreeSet<>();
        try (InputStream stream = jar.getInputStream(entry)) {
            new ClassReader(stream.readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    return mixinAnnotation(descriptor, targets);
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String methodDescriptor,
                        String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                            if ("Lorg/spongepowered/asm/mixin/injection/Inject;".equals(descriptor)
                                    || "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;".equals(descriptor)
                                    || "Lorg/spongepowered/asm/mixin/injection/Redirect;".equals(descriptor)) {
                                return methodNameVisitor(injected);
                            }
                            if ("Lorg/spongepowered/asm/mixin/Shadow;".equals(descriptor)) {
                                shadowMethods.add(name);
                            }
                            return null;
                        }
                    };
                }

                @Override
                public FieldVisitor visitField(int access, String name, String fieldDescriptor, String signature,
                        Object value) {
                    return new FieldVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                            if ("Lorg/spongepowered/asm/mixin/Shadow;".equals(descriptor)) {
                                shadowFields.add(name);
                            }
                            return null;
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return new MixinSource(targets, injected, shadowMethods, shadowFields);
    }

    private static AnnotationVisitor mixinAnnotation(String descriptor, Set<String> targets) {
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

    /** Reads the {@code method} element of an injection annotation, which may be a string or a string array. */
    private static AnnotationVisitor methodNameVisitor(Set<String> names) {
        return new AnnotationVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitArray(String name) {
                if (!"method".equals(name)) {
                    return null;
                }
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(String ignored, Object value) {
                        addMethodName(String.valueOf(value), names);
                    }
                };
            }

            @Override
            public void visit(String name, Object value) {
                if ("method".equals(name)) {
                    addMethodName(String.valueOf(value), names);
                }
            }
        };
    }

    /** Strips a descriptor suffix, because the annotations in this project name the method only. */
    private static void addMethodName(String value, Set<String> names) {
        int parenthesis = value.indexOf('(');
        names.add(parenthesis < 0 ? value : value.substring(0, parenthesis));
    }
}


