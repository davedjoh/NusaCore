package com.dave.nusacore.core.shop;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;

/** Replaces the price object in the loaded server config. A changed file must be reloaded by a restart. */
public final class ShopCatalogFile {
    private final Path path;
    private final ShopConfig initial;
    private String expected;

    private ShopCatalogFile(Path path, String expected) {
        this.path = path;
        this.expected = expected;
        initial = ShopConfig.parse(expected);
    }

    public static ShopCatalogFile load(Path path) throws IOException {
        return new ShopCatalogFile(path.toAbsolutePath(), Files.readString(path, StandardCharsets.UTF_8));
    }

    public ShopConfig config() { return initial; }

    /** Called on the I/O worker. Returns false without writing if the operator edited or replaced the config. */
    public synchronized boolean save(ShopCatalog catalog) throws IOException {
        if (!initial.complete() || initial.catalog().orElseThrow().buysEverything() || catalog.buysEverything()) {
            throw new IllegalArgumentException("The editor needs an explicit catalog with no default price");
        }
        if (!unchanged()) return false;

        var document = JsonParser.parseString(expected).getAsJsonObject();
        var prices = new com.google.gson.JsonObject();
        catalog.prices().forEach(prices::addProperty);
        document.add("prices", prices);
        String updated = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(document) + "\n";
        Path staged = Files.createTempFile(path.getParent(), ".nusacore-shop-", ".tmp");
        boolean moved = false;
        try {
            try (var output = FileChannel.open(staged, StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(updated.getBytes(StandardCharsets.UTF_8));
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            if (!unchanged()) return false;
            var permissions = Files.getFileAttributeView(path, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
            if (permissions != null) Files.setPosixFilePermissions(staged, permissions.readAttributes().permissions());
            Files.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            moved = true;
            expected = updated;
            return true;
        } finally {
            if (!moved) Files.deleteIfExists(staged);
        }
    }

    private boolean unchanged() throws IOException {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && expected.equals(Files.readString(path, StandardCharsets.UTF_8));
    }
}
