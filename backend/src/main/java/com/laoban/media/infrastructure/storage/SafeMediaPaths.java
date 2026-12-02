package com.laoban.media.infrastructure.storage;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;

/** Fail closed on existing symlinks, junctions and redirected directory components.
 * The configured root and its ancestors must be private to the backend operator.
 */
final class SafeMediaPaths {
    private SafeMediaPaths() {}

    static void directories(Path path, boolean create) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        Path current = absolute.getRoot();
        for (Path component : absolute) {
            current = current.resolve(component);
            if (create) {
                try {
                    Files.createDirectory(current);
                } catch (FileAlreadyExistsException ignored) {
                    // Inspect existing entry below; never follow an unchecked component.
                }
            }
            if (!directory(current)) {
                return;
            }
        }
    }

    static boolean directory(Path path) throws IOException {
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return false;
        }
        if (!attrs.isDirectory() || attrs.isSymbolicLink() || attrs.isOther()
                || !path.toRealPath().equals(path.toAbsolutePath().normalize())) {
            throw new IOException("Unsafe media directory");
        }
        return true;
    }

    static void regular(Path path) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attrs.isRegularFile() || attrs.isSymbolicLink() || attrs.isOther()
                || !path.toRealPath().equals(path.toAbsolutePath().normalize())) {
            throw new IOException("Missing or unsafe stored object");
        }
    }
}
