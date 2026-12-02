package jterm.files;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.stream.Stream;

/**
 * Remote files for servers without SFTP: transfers use the scp protocol ({@code scp -f} / {@code scp -t}) and
 * browsing runs {@code ls}, {@code mkdir}, {@code rm} and {@code mv} on the server.
 */
public class ScpFileSystem implements RemoteFileSystem {

    private static final String[] MONTHS = {"jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
            "nov", "dec"};

    private final Session session;

    public ScpFileSystem(Session session) {
        this.session = session;
    }

    @Override
    public String kind() {
        return "SCP";
    }

    @Override
    public String home() throws IOException {
        Result r = exec("pwd");
        String home = r.out.strip();
        if (r.status != 0 || !home.startsWith("/")) throw new IOException("Cannot read the home folder: " + r.err.strip());
        return home;
    }

    @Override
    public List<RemoteFile> list(String directory) throws IOException {
        Result r = exec("cd " + quote(directory) + " && LC_ALL=C ls -lAL");
        // ls exits with 1 when some entries (dangling links) cannot be read, but still lists the others
        if (r.status != 0 && r.out.isBlank()) {
            throw new IOException("Cannot list " + directory + ": " + r.err.strip());
        }
        return parseLs(directory, r.out, ZonedDateTime.now());
    }

    /** Parses {@code LC_ALL=C ls -lA} output. Lines it cannot read (devices, odd formats) are skipped. */
    static List<RemoteFile> parseLs(String directory, String output, ZonedDateTime now) {
        List<RemoteFile> files = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.isBlank() || line.startsWith("total ")) continue;
            String[] f = line.strip().split("\\s+", 9);
            if (f.length < 9 || f[0].length() < 10) continue;
            long size;
            try {
                size = Long.parseLong(f[4]);
            } catch (NumberFormatException e) {
                continue;
            }
            char type = f[0].charAt(0);
            String name = f[8];
            if (type == 'l' && name.contains(" -> ")) name = name.substring(0, name.indexOf(" -> "));
            if (name.equals(".") || name.equals("..")) continue;
            boolean dir = type == 'd';
            files.add(new RemoteFile(name, RemoteFileSystem.join(directory, name), dir, type == 'l',
                    dir ? -1 : size, time(f[5], f[6], f[7], now), f[0]));
        }
        return RemoteFileSystem.sorted(files);
    }

    /** "Mar 7 14:05" (this year, or last year when that would be in the future) or "Mar 7 2023". */
    private static Instant time(String month, String day, String timeOrYear, ZonedDateTime now) {
        try {
            int m = 1 + List.of(MONTHS).indexOf(month.toLowerCase(Locale.ROOT).substring(0, 3));
            if (m == 0) return null;
            int d = Integer.parseInt(day);
            ZoneId zone = now.getZone();
            if (timeOrYear.contains(":")) {
                String[] hm = timeOrYear.split(":");
                LocalDateTime t = LocalDateTime.of(LocalDate.of(now.getYear(), m, d),
                        LocalTime.of(Integer.parseInt(hm[0]), Integer.parseInt(hm[1])));
                if (t.atZone(zone).isAfter(now.plusDays(1))) t = t.minusYears(1);
                return t.atZone(zone).toInstant();
            }
            return LocalDate.of(Integer.parseInt(timeOrYear), m, d).atStartOfDay(zone).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public void download(String remotePath, Path localFolder, TransferProgress progress) throws IOException {
        ChannelExec ch = scpChannel("scp -r -f " + quote(remotePath));
        try {
            InputStream in = ch.getInputStream();
            OutputStream out = ch.getOutputStream();
            ch.connect(20_000);
            Deque<Path> folders = new ArrayDeque<>();
            folders.push(localFolder);
            ack(out);
            int c;
            while ((c = in.read()) >= 0) {
                if (c == 1 || c == 2) throw new IOException("scp: " + readLine(in).strip());
                String line = readLine(in);
                switch (c) {
                    case 'T' -> ack(out);
                    case 'D' -> {
                        Path folder = folders.peek().resolve(safeName(line));
                        Files.createDirectories(folder);
                        folders.push(folder);
                        ack(out);
                    }
                    case 'E' -> {
                        if (folders.size() > 1) folders.pop();
                        ack(out);
                    }
                    case 'C' -> {
                        long size = Long.parseLong(line.split(" ", 3)[1]);
                        String name = safeName(line);
                        Path target = folders.peek().resolve(name);
                        ack(out);
                        progress.file(name, size);
                        try (OutputStream file = Files.newOutputStream(target)) {
                            copy(in, file, size, progress, () -> deleteQuietly(target));
                        }
                        readAck(in);
                        ack(out);
                    }
                    default -> throw new IOException("Unexpected scp response: " + (char) c + line);
                }
            }
        } catch (JSchException e) {
            throw new IOException("Cannot start scp on the server: " + e.getMessage(), e);
        } finally {
            ch.disconnect();
        }
    }

    @Override
    public void upload(Path local, String remoteFolder, TransferProgress progress) throws IOException {
        ChannelExec ch = scpChannel("scp -r -t " + quote(remoteFolder));
        try {
            InputStream in = ch.getInputStream();
            OutputStream out = ch.getOutputStream();
            ch.connect(20_000);
            readAck(in);
            send(local, in, out, progress);
            out.close();
            waitClosed(ch);
        } catch (JSchException e) {
            throw new IOException("Cannot start scp on the server: " + e.getMessage(), e);
        } finally {
            ch.disconnect();
        }
    }

    private void send(Path local, InputStream in, OutputStream out, TransferProgress progress) throws IOException {
        String name = local.getFileName().toString();
        if (name.contains("\n")) throw new IOException("Unsupported file name: " + name);
        if (Files.isDirectory(local)) {
            out.write(("D0755 0 " + name + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            readAck(in);
            try (Stream<Path> children = Files.list(local)) {
                for (Path child : children.toList()) send(child, in, out, progress);
            }
            out.write("E\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            readAck(in);
        } else {
            long size = Files.size(local);
            out.write(("C0644 " + size + " " + name + "\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            readAck(in);
            progress.file(name, size);
            try (InputStream file = Files.newInputStream(local)) {
                copy(file, out, size, progress, () -> { });
            }
            out.write(0);
            out.flush();
            readAck(in);
        }
    }

    @Override
    public void mkdir(String path) throws IOException {
        check(exec("mkdir -- " + quote(path)), "Cannot create " + path);
    }

    @Override
    public void delete(RemoteFile file) throws IOException {
        check(exec("rm -rf -- " + quote(file.path())), "Cannot delete " + file.path());
    }

    @Override
    public void rename(String from, String to) throws IOException {
        check(exec("mv -- " + quote(from) + " " + quote(to)), "Cannot rename " + from);
    }

    @Override
    public void close() {
        // channels are opened per operation; the session belongs to the terminal
    }

    // ================================================================================================================

    private record Result(int status, String out, String err) {
    }

    private Result exec(String command) throws IOException {
        ChannelExec ch;
        try {
            ch = channel(command);
        } catch (JSchException e) {
            throw new IOException(e.getMessage(), e);
        }
        try {
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            ch.setErrStream(err);
            InputStream in = ch.getInputStream();
            ch.connect(20_000);
            String out = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            waitClosed(ch);
            return new Result(ch.getExitStatus(), out, err.toString(StandardCharsets.UTF_8));
        } catch (JSchException e) {
            throw new IOException(e.getMessage(), e);
        } finally {
            ch.disconnect();
        }
    }

    private ChannelExec scpChannel(String command) throws IOException {
        try {
            return channel(command);
        } catch (JSchException e) {
            throw new IOException("Cannot start scp on the server: " + e.getMessage(), e);
        }
    }

    private ChannelExec channel(String command) throws JSchException {
        ChannelExec ch = (ChannelExec) session.openChannel("exec");
        ch.setCommand(command);
        return ch;
    }

    private static void waitClosed(ChannelExec ch) {
        for (int i = 0; i < 500 && !ch.isClosed(); i++) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static void check(Result r, String what) throws IOException {
        if (r.status != 0) throw new IOException(what + ": " + (r.err.isBlank() ? "exit status " + r.status : r.err.strip()));
    }

    private static void copy(InputStream in, OutputStream out, long size, TransferProgress progress, Runnable onCancel)
            throws IOException {
        byte[] buf = new byte[32 * 1024];
        long left = size;
        while (left > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, left));
            if (n < 0) throw new IOException("Connection closed during the transfer");
            out.write(buf, 0, n);
            left -= n;
            if (!progress.bytes(n)) {
                onCancel.run();
                throw new CancellationException("Transfer cancelled");
            }
        }
    }

    private static void ack(OutputStream out) throws IOException {
        out.write(0);
        out.flush();
    }

    private static void readAck(InputStream in) throws IOException {
        int b = in.read();
        if (b == 0) return;
        if (b < 0) throw new IOException("scp closed the connection");
        throw new IOException("scp: " + readLine(in).strip());
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0 && b != '\n') line.write(b);
        return line.toString(StandardCharsets.UTF_8);
    }

    /** The name of a "C" or "D" record; refuses names that would escape the target folder. */
    private static String safeName(String record) throws IOException {
        String[] parts = record.split(" ", 3);
        if (parts.length < 3) throw new IOException("Unexpected scp record: " + record);
        String name = parts[2];
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")) {
            throw new IOException("Refusing the file name sent by the server: " + name);
        }
        return name;
    }

    private static void deleteQuietly(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // best effort
        }
    }

    /** Single-quotes for the remote POSIX shell. */
    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
