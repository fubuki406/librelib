package librelib.engine;

/** A failure inside ProjectLibre or while reading/writing a {@code .pod} file (CLI exit code 2). */
public class EngineException extends Exception {

    public EngineException(String message) {
        super(message);
    }

    public EngineException(String message, Throwable cause) {
        super(message, cause);
    }
}
