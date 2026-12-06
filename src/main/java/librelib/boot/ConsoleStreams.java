package librelib.boot;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.logging.LogManager;

/**
 * User-facing console streams, separate from {@code System.out/err}.
 *
 * <p>ProjectLibre writes progress messages and swallowed stack traces to System.out/err. Unless
 * {@code --verbose} is given, {@link #install(boolean)} redirects those into a bounded in-memory buffer
 * ({@link #capturedLog()}), so librelib's own output stays clean and machine-readable while the last part
 * of ProjectLibre's log is still available for error messages.
 */
public final class ConsoleStreams {

    private static final int MAX_CAPTURE = 64 * 1024;

    private final PrintStream out;
    private final PrintStream err;
    private final TailBuffer capture;

    private ConsoleStreams(PrintStream out, PrintStream err, TailBuffer capture) {
        this.out = out;
        this.err = err;
        this.capture = capture;
    }

    /** Takes over System.out/err. With {@code verbose}, ProjectLibre's output goes to stderr instead of the buffer. */
    public static ConsoleStreams install(boolean verbose) {
        PrintStream realOut = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        PrintStream realErr = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        if (verbose) {
            System.setOut(realErr);
            return new ConsoleStreams(realOut, realErr, null);
        }
        TailBuffer buffer = new TailBuffer(MAX_CAPTURE);
        PrintStream sink = new PrintStream(buffer, true, StandardCharsets.UTF_8);
        System.setOut(sink);
        System.setErr(sink);
        LogManager.getLogManager().reset();
        return new ConsoleStreams(realOut, realErr, buffer);
    }

    static ConsoleStreams passThrough() {
        return new ConsoleStreams(System.out, System.err, null);
    }

    public PrintStream out() {
        return out;
    }

    public PrintStream err() {
        return err;
    }

    /** The tail of what ProjectLibre printed (empty in verbose mode, where it was shown directly). */
    public String capturedLog() {
        return capture == null ? "" : capture.text();
    }

    /** Keeps only the last {@code max} bytes written. */
    private static final class TailBuffer extends OutputStream {
        private final int max;
        private final ByteArrayOutputStream buf = new ByteArrayOutputStream();

        TailBuffer(int max) {
            this.max = max;
        }

        @Override
        public synchronized void write(int b) {
            buf.write(b);
            trim();
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            buf.write(b, off, len);
            trim();
        }

        private void trim() {
            if (buf.size() > 2 * max) {
                byte[] all = buf.toByteArray();
                buf.reset();
                buf.write(all, all.length - max, max);
            }
        }

        synchronized String text() {
            byte[] all = buf.toByteArray();
            int from = Math.max(0, all.length - max);
            return new String(all, from, all.length - from, StandardCharsets.UTF_8);
        }
    }
}
