package librelib.testing;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.nio.file.Files;
import java.nio.file.Path;

/** Enables a test only when the build found a ProjectLibre jar and its classes are on the test class path. */
public final class ProjectLibreAvailable implements ExecutionCondition {

    /** Set by build.gradle.kts to the jar the build compiled against (empty if none). */
    public static final String JAR_PROPERTY = "librelib.projectlibre.jar";

    public static Path jar() {
        String p = System.getProperty(JAR_PROPERTY, "");
        return p.isBlank() ? null : Path.of(p);
    }

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        Path jar = jar();
        if (jar == null || !Files.isRegularFile(jar)) {
            return ConditionEvaluationResult.disabled("ProjectLibre not found (" + JAR_PROPERTY + " unset)");
        }
        try {
            Class.forName("com.projectlibre1.pm.task.Project", false, getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            return ConditionEvaluationResult.disabled("ProjectLibre classes not on the test class path");
        }
        return ConditionEvaluationResult.enabled("ProjectLibre at " + jar);
    }
}
