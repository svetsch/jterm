package jterm.files;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.SftpProgressMonitor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.stream.Stream;

/** Remote files over the SSH session's SFTP subsystem. */
public class SftpFileSystem implements RemoteFileSystem {

    private final ChannelSftp sftp;

    public SftpFileSystem(Session session) throws JSchException {
        sftp = (ChannelSftp) session.openChannel("sftp");
        sftp.connect(20_000);
    }

    @Override
    public String kind() {
        return "SFTP";
    }

    @Override
    public String home() throws IOException {
        try {
            return sftp.getHome();
        } catch (SftpException e) {
            throw io("Cannot read the home folder", e);
        }
    }

    @Override
    public List<RemoteFile> list(String directory) throws IOException {
        List<RemoteFile> files = new ArrayList<>();
        try {
            for (Object o : sftp.ls(directory)) {
                ChannelSftp.LsEntry e = (ChannelSftp.LsEntry) o;
                String name = e.getFilename();
                if (name.equals(".") || name.equals("..")) continue;
                String path = RemoteFileSystem.join(directory, name);
                SftpATTRS a = e.getAttrs();
                boolean dir = a.isDir();
                if (a.isLink()) {
                    try {
                        dir = sftp.stat(path).isDir();
                    } catch (SftpException broken) {
                        // dangling link: shown as a file
                    }
                }
                files.add(new RemoteFile(name, path, dir, a.isLink(), dir ? -1 : a.getSize(),
                        Instant.ofEpochSecond(a.getMTime() & 0xFFFFFFFFL), a.getPermissionsString()));
            }
        } catch (SftpException e) {
            throw io("Cannot list " + directory, e);
        }
        return RemoteFileSystem.sorted(files);
    }

    @Override
    public void download(String remotePath, Path localFolder, TransferProgress progress) throws IOException {
        try {
            Path target = localFolder.resolve(RemoteFileSystem.name(remotePath));
            if (sftp.stat(remotePath).isDir()) {
                Files.createDirectories(target);
                for (RemoteFile child : list(remotePath)) download(child.path(), target, progress);
            } else {
                Monitor m = new Monitor(RemoteFileSystem.name(remotePath), progress);
                sftp.get(remotePath, target.toString(), m);
                m.check();
            }
        } catch (SftpException e) {
            throw io("Cannot download " + remotePath, e);
        }
    }

    @Override
    public void upload(Path local, String remoteFolder, TransferProgress progress) throws IOException {
        String target = RemoteFileSystem.join(remoteFolder, local.getFileName().toString());
        try {
            if (Files.isDirectory(local)) {
                try {
                    sftp.mkdir(target);
                } catch (SftpException exists) {
                    if (!sftp.stat(target).isDir()) throw exists;
                }
                try (Stream<Path> children = Files.list(local)) {
                    for (Path child : children.toList()) upload(child, target, progress);
                }
            } else {
                Monitor m = new Monitor(local.getFileName().toString(), progress);
                sftp.put(local.toString(), target, m, ChannelSftp.OVERWRITE);
                m.check();
            }
        } catch (SftpException e) {
            throw io("Cannot upload " + local.getFileName() + " to " + remoteFolder, e);
        }
    }

    @Override
    public void mkdir(String path) throws IOException {
        try {
            sftp.mkdir(path);
        } catch (SftpException e) {
            throw io("Cannot create " + path, e);
        }
    }

    @Override
    public void delete(RemoteFile file) throws IOException {
        try {
            if (file.directory() && !file.link()) {
                for (RemoteFile child : list(file.path())) delete(child);
                sftp.rmdir(file.path());
            } else {
                sftp.rm(file.path());
            }
        } catch (SftpException e) {
            throw io("Cannot delete " + file.path(), e);
        }
    }

    @Override
    public void rename(String from, String to) throws IOException {
        try {
            sftp.rename(from, to);
        } catch (SftpException e) {
            throw io("Cannot rename " + from, e);
        }
    }

    @Override
    public void close() {
        sftp.disconnect();
    }

    private static IOException io(String what, SftpException e) {
        String reason = e.getMessage() == null || e.getMessage().isBlank() ? "error " + e.id : e.getMessage();
        return new IOException(what + ": " + reason, e);
    }

    /** Adapts JSch's progress callbacks; remembers a cancel so it can be reported as such. */
    private static class Monitor implements SftpProgressMonitor {
        private final String name;
        private final TransferProgress progress;
        private boolean cancelled;

        Monitor(String name, TransferProgress progress) {
            this.name = name;
            this.progress = progress;
        }

        @Override
        public void init(int op, String src, String dest, long max) {
            progress.file(name, max);
        }

        @Override
        public boolean count(long count) {
            if (!progress.bytes(count)) cancelled = true;
            return !cancelled;
        }

        @Override
        public void end() {
        }

        void check() {
            if (cancelled) throw new CancellationException("Transfer cancelled");
        }
    }
}
