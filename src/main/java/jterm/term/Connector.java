package jterm.term;

import com.techsenger.jeditermfx.core.TtyConnector;
import com.techsenger.jeditermfx.core.util.TermSize;
import jterm.model.Profile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.SequenceInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;

/** Base of the built-in protocol clients: a byte stream pair exposed to the JediTermFX terminal. */
public abstract class Connector implements TtyConnector {

    protected final Profile profile;
    protected final FxPrompts prompts;
    protected final Charset charset;
    private final PromptWatcher watcher;
    private final StringBuilder notices = new StringBuilder();
    private final CountDownLatch done = new CountDownLatch(1);
    private InputStream in;
    private OutputStream out;
    private Reader reader;
    private volatile boolean closed;
    protected volatile int columns = 80;
    protected volatile int rows = 24;

    protected Connector(Profile profile, FxPrompts prompts) {
        this.profile = profile;
        this.prompts = prompts;
        Charset cs;
        try {
            cs = Charset.forName(profile.charset == null || profile.charset.isBlank() ? "UTF-8" : profile.charset);
        } catch (RuntimeException e) {
            cs = StandardCharsets.UTF_8;
        }
        this.charset = cs;
        this.watcher = new PromptWatcher(this::writeQuietly);
    }

    /** Connects (blocking, called off the FX thread). Implementations end by calling {@link #setStreams}. */
    public abstract void open() throws Exception;

    /** Releases the connection's resources. */
    protected abstract void doClose();

    /** Called when the terminal is resized. */
    protected void onResize(int columns, int rows) {
    }

    protected void setStreams(InputStream input, OutputStream output) {
        InputStream source = input;
        if (!notices.isEmpty()) {
            byte[] prefix = notices.toString().replace("\n", "\r\n").getBytes(charset);
            source = new SequenceInputStream(new ByteArrayInputStream(prefix), input);
        }
        this.in = source;
        this.out = output;
        this.reader = new InputStreamReader(source, charset);
    }

    /** Text shown in the terminal before the remote output (banners, warnings). */
    protected void notice(String text) {
        notices.append("\u001B[33m").append(text).append("\u001B[0m\n");
    }

    public PromptWatcher prompts() {
        return watcher;
    }

    public void setInitialSize(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
    }

    // ---- TtyConnector ----------------------------------------------------------------------------------------

    @Override
    public int read(char[] buf, int offset, int length) throws IOException {
        int n;
        try {
            n = reader.read(buf, offset, length);
        } catch (IOException e) {
            if (closed) return -1;
            throw e;
        }
        if (n < 0) {
            done.countDown();
            return -1;
        }
        watcher.onOutput(buf, offset, n);
        return n;
    }

    @Override
    public void write(byte[] bytes) throws IOException {
        if (out == null || closed) return;
        out.write(bytes);
        out.flush();
    }

    @Override
    public void write(String string) throws IOException {
        write(string.getBytes(charset));
    }

    public void writeQuietly(String text) {
        try {
            write(text);
        } catch (IOException ignored) {
            // connection closing
        }
    }

    @Override
    public boolean isConnected() {
        return !closed && done.getCount() > 0;
    }

    @Override
    public int waitFor() throws InterruptedException {
        done.await();
        return 0;
    }

    @Override
    public boolean ready() throws IOException {
        return reader != null && reader.ready();
    }

    @Override
    public String getName() {
        return profile.name;
    }

    @Override
    public void resize(TermSize size) {
        columns = size.getColumns();
        rows = size.getRows();
        try {
            onResize(columns, rows);
        } catch (RuntimeException ignored) {
            // not supported by this connection
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        watcher.clear();
        try {
            doClose();
        } finally {
            done.countDown();
        }
    }

    public boolean isClosed() {
        return closed;
    }
}
