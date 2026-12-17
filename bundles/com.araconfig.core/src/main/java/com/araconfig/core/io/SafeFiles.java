package com.araconfig.core.io;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collection;

/**
 * File operations that never leave a half-written file behind and never
 * write through a symbolic link out of an output root.
 */
public final class SafeFiles {

    private SafeFiles() {
    }

    /**
     * Writes {@code data} to a temporary sibling, forces it to disk and moves
     * it over {@code target} (atomically where the file system supports it).
     * On any failure the original {@code target} is unchanged and the
     * temporary file is removed.
     */
    public static void atomicWrite(Path target, byte[] data) throws IOException {
        Path abs = target.toAbsolutePath();
        Path dir = abs.getParent();
        if (dir == null) {
            throw new IOException("No parent directory for " + target);
        }
        if (Files.isDirectory(abs, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(target + " is a directory");
        }
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, "." + abs.getFileName() + ".", ".tmp");
        try {
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                ch.write(java.nio.ByteBuffer.wrap(data));
                ch.force(true);
            }
            try {
                Files.move(tmp, abs, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, abs, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Rejects {@code target} unless it lies inside {@code root} without
     * passing through a symbolic link (or Windows junction) and is not itself
     * a link. {@code root} itself may be a link; it is resolved first.
     *
     * <p>Note: this is a check-then-write; a concurrent process that swaps a
     * directory for a link between check and write is not prevented.
     */
    public static Path containedTarget(Path root, String relative) throws IOException {
        Path realRoot = root.toAbsolutePath().normalize();
        if (Files.exists(realRoot)) {
            realRoot = realRoot.toRealPath();
        }
        Path target = realRoot.resolve(relative).normalize();
        if (!target.startsWith(realRoot) || target.equals(realRoot)) {
            throw new IOException("Refusing to write outside output directory: " + relative);
        }
        Path cur = realRoot;
        for (Path part : realRoot.relativize(target)) {
            cur = cur.resolve(part);
            if (Files.isSymbolicLink(cur) || isJunction(cur)) {
                throw new IOException("Refusing to write through symbolic link " + cur);
            }
        }
        return target;
    }

    private static boolean isJunction(Path p) {
        try {
            return Files.exists(p, LinkOption.NOFOLLOW_LINKS) && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                    && !p.toRealPath().equals(p.toAbsolutePath().normalize());
        } catch (IOException e) {
            return true;
        }
    }

    /** Canonical identity of a path for collision checks (resolves links of existing paths). */
    public static Path identity(Path p) {
        Path abs = p.toAbsolutePath().normalize();
        try {
            if (Files.exists(abs)) {
                return abs.toRealPath();
            }
            Path parent = abs.getParent();
            if (parent != null && Files.exists(parent)) {
                return parent.toRealPath().resolve(abs.getFileName());
            }
        } catch (IOException e) {
            return abs;
        }
        return abs;
    }

    /** True when {@code candidate} is the same file as any of {@code others}, following aliases. */
    public static boolean collides(Path candidate, Collection<Path> others) {
        Path id = identity(candidate);
        for (Path o : others) {
            if (identity(o).equals(id)) {
                return true;
            }
        }
        return false;
    }
}
