package jterm.files;

import java.time.Instant;

/**
 * An entry of a remote directory.
 *
 * @param path        absolute remote path
 * @param size        bytes, -1 when unknown
 * @param modified    null when unknown
 * @param permissions "drwxr-xr-x" style, may be empty
 */
public record RemoteFile(String name, String path, boolean directory, boolean link, long size, Instant modified,
                         String permissions) {
}
