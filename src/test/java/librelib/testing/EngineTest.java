package librelib.testing;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a test that needs the installed ProjectLibre. Tagged {@code engine} (exclude with
 * {@code ./gradlew test -PskipEngine}) and skipped automatically when ProjectLibre is not available.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Tag("engine")
@ExtendWith(ProjectLibreAvailable.class)
public @interface EngineTest {}
