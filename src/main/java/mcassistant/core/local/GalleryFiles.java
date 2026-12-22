package mcassistant.core.local;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Read-only PNG selection under the instance's own screenshots directory. */
public final class GalleryFiles {
    private GalleryFiles() {}
    private static final int MAX_BYTES = 24 * 1024 * 1024;
    private static final long PNG = 0x89504e470d0a1a0aL;

    public static List<Path> recent(Path instance) throws IOException {
        Path dir = instance.resolve("screenshots");
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) return List.of();
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || !dir.toRealPath().getParent().equals(instance.toRealPath()))
            throw new IOException("Invalid screenshots directory");
        try (var files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
                    .filter(f -> Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing((Path f) -> f.getFileName().toString()).reversed())
                    .limit(128).toList();
        }
    }

    public static byte[] read(Path instance, Path path) throws IOException {
        Path dir = instance.resolve("screenshots");
        if (!path.getParent().equals(dir) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)
                || !dir.toRealPath().getParent().equals(instance.toRealPath())
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png"))
            throw new IOException("Not a screenshot");
        try (var in = Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(MAX_BYTES + 1);
            if (data.length < 33 || data.length > MAX_BYTES) throw new IOException("Invalid PNG length");
            var bytes = ByteBuffer.wrap(data);
            if (bytes.getLong() != PNG || bytes.getInt() != 13 || bytes.getInt() != 0x49484452)
                throw new IOException("PNG header expected");
            int width = bytes.getInt(), height = bytes.getInt();
            if (width < 1 || height < 1 || width > 8192 || height > 8192 || (long) width * height > 16_777_216)
                throw new IOException("Image dimensions unsupported");
            return data;
        }
    }
}
