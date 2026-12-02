package jterm.files;

import com.jcraft.jsch.Session;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteFilesTest {

    /** A local folder "project" with a file, a sub-folder and a file with a space in its name. */
    private static Path localTree(Path dir) throws Exception {
        Path project = Files.createDirectories(dir.resolve("project"));
        Files.writeString(project.resolve("readme.txt"), "hello from jterm\n");
        Files.createDirectories(project.resolve("src"));
        Files.write(project.resolve("src").resolve("data file.bin"), new byte[100_000]);
        return project;
    }

    private static void assertSameTree(Path expected, Path actual) throws Exception {
        assertEquals(Files.readString(expected.resolve("readme.txt")), Files.readString(actual.resolve("readme.txt")));
        assertEquals(100_000, Files.size(actual.resolve("src").resolve("data file.bin")));
    }

    @Test
    void sftpBrowseUploadDownloadRenameDelete(@TempDir Path tmp) throws Exception {
        Path root = Files.createDirectories(tmp.resolve("server"));
        try (TestSshServer server = new TestSshServer(root, tmp.resolve("hostkey"), true)) {
            Session session = server.connect();
            try (RemoteFileSystem fs = RemoteFileSystems.open(session)) {
                assertEquals("SFTP", fs.kind());
                String home = fs.home();
                fs.mkdir(RemoteFileSystem.join(home, "docs"));
                String docs = RemoteFileSystem.join(home, "docs");

                Path project = localTree(Files.createDirectories(tmp.resolve("local")));
                fs.upload(project, docs, TransferProgress.NONE);
                assertTrue(Files.isRegularFile(root.resolve("docs/project/src/data file.bin")), "uploaded on the server");

                List<RemoteFile> list = fs.list(RemoteFileSystem.join(docs, "project"));
                assertEquals(List.of("src", "readme.txt"), list.stream().map(RemoteFile::name).toList(), "folders first");
                assertTrue(list.get(0).directory());
                assertEquals(17, list.get(1).size());

                Path back = Files.createDirectories(tmp.resolve("back"));
                fs.download(RemoteFileSystem.join(docs, "project"), back, TransferProgress.NONE);
                assertSameTree(project, back.resolve("project"));

                String renamed = RemoteFileSystem.join(docs, "renamed");
                fs.rename(RemoteFileSystem.join(docs, "project"), renamed);
                assertTrue(Files.isDirectory(root.resolve("docs/renamed/src")));

                RemoteFile folder = fs.list(docs).get(0);
                fs.delete(folder);
                assertFalse(Files.exists(root.resolve("docs/renamed")), "folders are deleted recursively");
            } finally {
                session.disconnect();
            }
        }
    }

    @Test
    void cancellingATransferStopsIt(@TempDir Path tmp) throws Exception {
        Path root = Files.createDirectories(tmp.resolve("server"));
        Files.write(root.resolve("big.bin"), new byte[2_000_000]);
        try (TestSshServer server = new TestSshServer(root, tmp.resolve("hostkey"), true)) {
            Session session = server.connect();
            try (RemoteFileSystem fs = RemoteFileSystems.open(session)) {
                TransferProgress cancelAfterFirstBlock = new TransferProgress() {
                    @Override
                    public void file(String name, long size) {
                    }

                    @Override
                    public boolean bytes(long count) {
                        return false;
                    }
                };
                Path local = Files.createDirectories(tmp.resolve("local"));
                assertThrows(CancellationException.class,
                        () -> fs.download(RemoteFileSystem.join(fs.home(), "big.bin"), local, cancelAfterFirstBlock));
            } finally {
                session.disconnect();
            }
        }
    }

    @Test
    void scpIsUsedWhenTheServerHasNoSftp(@TempDir Path tmp) throws Exception {
        Path root = Files.createDirectories(tmp.resolve("server"));
        try (TestSshServer server = new TestSshServer(root, tmp.resolve("hostkey"), false)) {
            Session session = server.connect();
            try (RemoteFileSystem fs = RemoteFileSystems.open(session)) {
                assertEquals("SCP", fs.kind());
                assertEquals("/", fs.home());

                Path project = localTree(Files.createDirectories(tmp.resolve("local")));
                long[] bytes = new long[1];
                TransferProgress counting = new TransferProgress() {
                    @Override
                    public void file(String name, long size) {
                    }

                    @Override
                    public boolean bytes(long count) {
                        bytes[0] += count;
                        return true;
                    }
                };
                fs.upload(project, "/", counting);
                assertTrue(Files.isRegularFile(root.resolve("project/src/data file.bin")));
                assertEquals(100_017, bytes[0]);

                Path back = Files.createDirectories(tmp.resolve("back"));
                fs.download("/project", back, TransferProgress.NONE);
                assertSameTree(project, back.resolve("project"));
            } finally {
                session.disconnect();
            }
        }
    }

    @Test
    void lsOutputIsParsed() {
        String out = """
                total 24
                drwxr-xr-x  2 bob staff  4096 Mar  7 14:05 logs
                -rw-r--r--  1 bob staff   123 Dec 24  2023 old notes.txt
                lrwxrwxrwx  1 bob staff     9 Jan  2 09:00 current -> releases/1
                crw-rw-rw-  1 root root 1,  3 Jan  1 00:00 null
                -rwxr-xr-x  1 bob staff 98765 Nov 30 23:59 run.sh
                """;
        ZonedDateTime now = ZonedDateTime.of(2026, 3, 10, 12, 0, 0, 0, ZoneOffset.UTC);
        List<RemoteFile> files = ScpFileSystem.parseLs("/srv/app", out, now);
        assertEquals(List.of("logs", "current", "old notes.txt", "run.sh"), files.stream().map(RemoteFile::name).toList());
        RemoteFile logs = files.get(0);
        assertTrue(logs.directory());
        assertEquals("/srv/app/logs", logs.path());
        assertEquals(ZonedDateTime.of(2026, 3, 7, 14, 5, 0, 0, ZoneOffset.UTC).toInstant(), logs.modified());
        assertTrue(files.get(1).link());
        assertEquals(ZonedDateTime.of(2023, 12, 24, 0, 0, 0, 0, ZoneOffset.UTC).toInstant(), files.get(2).modified());
        assertEquals(ZonedDateTime.of(2025, 11, 30, 23, 59, 0, 0, ZoneOffset.UTC).toInstant(), files.get(3).modified(),
                "a date after today belongs to last year");
        assertEquals(98765, files.get(3).size());
    }

    @Test
    void remotePaths() {
        assertEquals("/a/b", RemoteFileSystem.join("/a", "b"));
        assertEquals("/b", RemoteFileSystem.join("/", "b"));
        assertEquals("/a", RemoteFileSystem.parent("/a/b"));
        assertEquals("/", RemoteFileSystem.parent("/a"));
        assertEquals("b", RemoteFileSystem.name("/a/b/"));
        assertEquals("'it'\\''s'", ScpFileSystem.quote("it's"));
    }
}
