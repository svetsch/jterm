package jterm.files;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Files of the server an SSH terminal tab is connected to. Calls block: run them off the JavaFX thread, one at a
 * time (implementations are not thread-safe).
 */
public interface RemoteFileSystem extends AutoCloseable {

    /** "SFTP" or "SCP". */
    String kind();

    /** The login directory. */
    String home() throws IOException;

    /** The directory's entries, without "." and "..", folders first then by name. */
    List<RemoteFile> list(String directory) throws IOException;

    /** Copies a remote file or folder (recursively) into the local folder. */
    void download(String remotePath, Path localFolder, TransferProgress progress) throws IOException;

    /** Copies a local file or folder (recursively) into the remote folder, replacing files of the same name. */
    void upload(Path local, String remoteFolder, TransferProgress progress) throws IOException;

    void mkdir(String path) throws IOException;

    /** Deletes a file, or a folder with everything in it. */
    void delete(RemoteFile file) throws IOException;

    void rename(String from, String to) throws IOException;

    @Override
    void close();

    // ---- Remote paths (always "/" separated) -------------------------------------------------------------------

    static String join(String folder, String name) {
        if (folder == null || folder.isEmpty()) return name;
        return folder.endsWith("/") ? folder + name : folder + "/" + name;
    }

    static String parent(String path) {
        if (path == null || path.isEmpty() || path.equals("/")) return "/";
        String p = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        int i = p.lastIndexOf('/');
        return i <= 0 ? "/" : p.substring(0, i);
    }

    static String name(String path) {
        String p = path.endsWith("/") && path.length() > 1 ? path.substring(0, path.length() - 1) : path;
        return p.substring(p.lastIndexOf('/') + 1);
    }

    /** Folders first, then by name ignoring case. */
    static List<RemoteFile> sorted(List<RemoteFile> files) {
        return files.stream().sorted((a, b) -> a.directory() != b.directory() ? (a.directory() ? -1 : 1)
                : a.name().compareToIgnoreCase(b.name())).toList();
    }
}
