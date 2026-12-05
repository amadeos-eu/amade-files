package eu.amadeos.apps.files.service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What the Properties dialog shows: the facts of one file or folder, the total size of folders and
 * selections (counted in the background), and the permissions, which the owner can change.
 */
public final class FileProperties {

    /**
     * One file, folder or link.
     *
     * @param location      the folder it is in, null for the root
     * @param type          "Folder", "PNG image", … with the media type where it is known
     * @param linkTarget    for a symbolic link the path it points to, null otherwise
     * @param brokenLink    the link points to nothing; the other facts are those of the link itself
     * @param size          bytes of a file; for a folder see {@link #count}
     * @param created       null where the file system does not keep it
     * @param permissions   null where the file system has no POSIX permissions
     * @param canChange     the user may change the permissions (owner or root)
     */
    public record Info(Path path, String name, Path location, String type, boolean directory, Path linkTarget,
                       boolean brokenLink, long size, Instant created, Instant modified, Instant accessed,
                       String owner, String group, Set<PosixFilePermission> permissions, boolean canChange,
                       String fileSystem) {

        public boolean symlink() {
            return linkTarget != null;
        }
    }

    /** What a folder or a selection holds, the folders themselves included. */
    public record Totals(long bytes, long files, long folders, long unreadable) {
        public static final Totals NONE = new Totals(0, 0, 0, 0);
    }

    private FileProperties() {
    }

    // --8<-- [start:read]
    public static Info read(Path path) throws IOException {
        Path link = Files.isSymbolicLink(path) ? Files.readSymbolicLink(path) : null;
        boolean broken = link != null && !Files.exists(path);
        LinkOption[] how = broken ? new LinkOption[]{LinkOption.NOFOLLOW_LINKS} : new LinkOption[0];
        BasicFileAttributes basic = Files.readAttributes(path, BasicFileAttributes.class, how);
        String owner = "";
        String group = "";
        Set<PosixFilePermission> permissions = null;
        try {
            PosixFileAttributes posix = Files.readAttributes(path, PosixFileAttributes.class, how);
            owner = posix.owner().getName();
            group = posix.group().getName();
            permissions = EnumSet.noneOf(PosixFilePermission.class);
            permissions.addAll(posix.permissions());
        } catch (UnsupportedOperationException | IOException e) {
            try {
                owner = Files.getOwner(path, how).getName();
            } catch (UnsupportedOperationException | IOException ignored) {
                // no owner either, as on some network shares
            }
        }
        String user = System.getProperty("user.name", "");
        boolean canChange = permissions != null && !broken && (owner.equals(user) || "root".equals(user));
        Instant created = basic.creationTime() == null ? null : basic.creationTime().toInstant();
        if (Instant.EPOCH.equals(created)) created = null;
        String name = path.getFileName() == null ? path.toString() : path.getFileName().toString();
        return new Info(path, name, path.getParent(), type(path, basic, broken), basic.isDirectory(), link, broken,
                basic.isDirectory() ? 0 : basic.size(), created, basic.lastModifiedTime().toInstant(),
                basic.lastAccessTime().toInstant(), owner, group, permissions, canChange, fileSystem(path));
    }
    // --8<-- [end:read]

    private static String fileSystem(Path path) {
        try {
            FileStore store = Files.getFileStore(path);
            return store.type();
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private static final Map<String, String> KINDS = Map.ofEntries(
            Map.entry("text/plain", "Plain text"),
            Map.entry("text/html", "Web page"),
            Map.entry("application/pdf", "PDF document"),
            Map.entry("application/zip", "ZIP archive"),
            Map.entry("application/x-tar", "Tar archive"),
            Map.entry("application/gzip", "Gzip archive"),
            Map.entry("application/x-compressed-tar", "Tar archive (gzip)"),
            Map.entry("application/epub+zip", "E-book (EPUB)"),
            Map.entry("application/vnd.oasis.opendocument.text", "Text document (ODF)"),
            Map.entry("application/vnd.oasis.opendocument.spreadsheet", "Spreadsheet (ODF)"),
            Map.entry("application/vnd.debian.binary-package", "Debian package"),
            Map.entry("application/x-executable", "Program"),
            Map.entry("application/x-shellscript", "Shell script"),
            Map.entry("inode/directory", "Folder"));

    /** "PNG image (image/png)", "Folder", "Link to a folder", "Broken link"; the media type where Java knows it. */
    static String type(Path path, BasicFileAttributes basic, boolean broken) {
        if (broken) return "Broken link";
        String what;
        if (basic.isDirectory()) {
            what = "Folder";
        } else if (!basic.isRegularFile()) {
            what = "Special file (device, pipe or socket)";
        } else {
            String mime = null;
            try {
                mime = Files.probeContentType(path);
            } catch (IOException | RuntimeException ignored) {
                // unknown
            }
            if (mime == null) {
                what = basic.size() == 0 ? "Empty file" : Files.isExecutable(path) ? "Program" : "File";
            } else {
                what = describe(mime) + " (" + mime + ")";
            }
        }
        return Files.isSymbolicLink(path) ? "Link to " + lowerFirst(what) : what;
    }

    static String describe(String mime) {
        String known = KINDS.get(mime);
        if (known != null) return known;
        int slash = mime.indexOf('/');
        String top = slash < 0 ? mime : mime.substring(0, slash);
        String sub = slash < 0 ? "" : mime.substring(slash + 1).replaceFirst("^(x-|vnd\\.)", "");
        String shortSub = sub.length() <= 5 ? sub.toUpperCase(Locale.ROOT) : sub;
        return switch (top) {
            case "image" -> shortSub + " image";
            case "audio" -> shortSub + " audio";
            case "video" -> shortSub + " video";
            case "text" -> shortSub + " text";
            case "font" -> shortSub + " font";
            default -> "File";
        };
    }

    private static String lowerFirst(String s) {
        return s.isEmpty() || s.startsWith("PDF") || s.startsWith("ZIP") ? s
                : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    // --8<-- [start:count]
    /**
     * Adds up the files below the paths, without following links and without other file systems mounted below. {@code progress} hears about the totals now and
     * then while counting; stops early when {@code cancelled} says so and returns what was counted so far.
     */
    public static Totals count(List<Path> paths, BooleanSupplier cancelled, Consumer<Totals> progress) {
        long[] t = new long[4];
        long[] last = {System.nanoTime()};
        for (Path root : paths) {
            if (cancelled.getAsBoolean()) break;
            Object device = device(root);
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (cancelled.getAsBoolean()) return FileVisitResult.TERMINATE;
                        // Like du -x: other file systems mounted below (a USB stick in /media, /proc) are left out.
                        if (device != null && !dir.equals(root) && !device.equals(device(dir))) return FileVisitResult.SKIP_SUBTREE;
                        t[2]++;
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (cancelled.getAsBoolean()) return FileVisitResult.TERMINATE;
                        t[0] += attrs.size();
                        t[1]++;
                        long now = System.nanoTime();
                        if (progress != null && now - last[0] > 150_000_000L) {
                            last[0] = now;
                            progress.accept(new Totals(t[0], t[1], t[2], t[3]));
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException e) {
                        t[3]++;
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                t[3]++;
            }
        }
        return new Totals(t[0], t[1], t[2], t[3]);
    }
    // --8<-- [end:count]

    /** The device number of the file system that holds the path, null where Java does not tell. */
    private static Object device(Path path) {
        try {
            return Files.getAttribute(path, "unix:dev", LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public static void setPermissions(Path path, Set<PosixFilePermission> permissions) throws IOException {
        Files.setPosixFilePermissions(path, permissions);
    }

    /** {@code 755}. */
    public static String octal(Set<PosixFilePermission> permissions) {
        int bits = 0;
        for (PosixFilePermission p : permissions) bits |= 1 << (8 - p.ordinal());
        return String.format("%03o", bits);
    }
}
