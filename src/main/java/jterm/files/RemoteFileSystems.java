package jterm.files;

import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;

import java.io.IOException;

/** Opens the files of an SSH session. */
public final class RemoteFileSystems {

    private RemoteFileSystems() {
    }

    /** SFTP when the server offers it, otherwise scp with shell commands for browsing. */
    public static RemoteFileSystem open(Session session) throws IOException {
        try {
            return new SftpFileSystem(session);
        } catch (JSchException sftpUnavailable) {
            ScpFileSystem scp = new ScpFileSystem(session);
            scp.home(); // fails when the server cannot run commands either
            return scp;
        }
    }
}
