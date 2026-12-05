package eu.amadeos.apps.files.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class FilePropertiesTest {
    @TempDir
    Path dir;

    @Test
    void readsAFile() throws IOException {
        Path file = Files.writeString(dir.resolve("notes.txt"), "hello");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        FileProperties.Info info = FileProperties.read(file);
        assertEquals("notes.txt", info.name());
        assertEquals(dir, info.location());
        assertEquals(5, info.size());
        assertFalse(info.directory());
        assertFalse(info.symlink());
        assertEquals(System.getProperty("user.name"), info.owner());
        assertTrue(info.canChange());
        assertEquals("640", FileProperties.octal(info.permissions()));
        assertNotNull(info.modified());
    }

    @Test
    void readsLinksAndBrokenLinks() throws IOException {
        Path target = Files.createDirectory(dir.resolve("photos"));
        Path link = Files.createSymbolicLink(dir.resolve("pics"), target);
        FileProperties.Info info = FileProperties.read(link);
        assertEquals(target, info.linkTarget());
        assertTrue(info.directory());
        assertEquals("Link to folder", info.type());
        Path broken = Files.createSymbolicLink(dir.resolve("gone"), dir.resolve("nothing"));
        FileProperties.Info none = FileProperties.read(broken);
        assertTrue(none.brokenLink());
        assertEquals("Broken link", none.type());
        assertFalse(none.canChange());
    }

    @Test
    void countsFoldersAndCanBeStopped() throws IOException {
        Path a = Files.createDirectories(dir.resolve("a/b"));
        Files.write(a.resolve("one"), new byte[1000]);
        Files.write(dir.resolve("a/two"), new byte[24]);
        Path single = Files.write(dir.resolve("three"), new byte[3]);
        FileProperties.Totals t = FileProperties.count(List.of(dir.resolve("a"), single), () -> false, null);
        assertEquals(new FileProperties.Totals(1027, 3, 2, 0), t);
        AtomicBoolean stop = new AtomicBoolean(true);
        assertEquals(FileProperties.Totals.NONE, FileProperties.count(List.of(dir), stop::get, null));
    }

    @Test
    void changesPermissions() throws IOException {
        Path file = Files.writeString(dir.resolve("run.sh"), "#!/bin/sh\n");
        FileProperties.setPermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        assertEquals("755", FileProperties.octal(Files.getPosixFilePermissions(file)));
    }

    @Test
    void describesMediaTypes() {
        assertEquals("PNG image", FileProperties.describe("image/png"));
        assertEquals("PDF document", FileProperties.describe("application/pdf"));
        assertEquals("File", FileProperties.describe("application/octet-stream"));
    }
}
