import librelib.boot.ProjectLibreLocator

plugins {
    java
    application
}

group = "librelib"
version = "0.1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

// ProjectLibre is never redistributed (CPAL): compile against the user's installation.
// Discovery: -PprojectlibreJar=… → env LIBRELIB_PROJECTLIBRE_HOME → known locations → `projectlibre` on PATH.
val projectlibreLocation: ProjectLibreLocator.Result =
    ProjectLibreLocator.locate(providers.gradleProperty("projectlibreJar").orNull)
val projectlibreJar: File? = projectlibreLocation.found().map { it.jar().toFile() }.orElse(null)

// Mandatory runtime settings (docs/decisions.md D4). Also enforced in code by RuntimeSetup.
val runtimeJvmArgs = listOf(
    "-Djava.awt.headless=true",
    "-Duser.timezone=UTC",
    "-Duser.language=en",
    "-Duser.country=US",
    "-Dfile.encoding=UTF-8",
    "-Dstdout.encoding=UTF-8",
    "-Dstderr.encoding=UTF-8",
)

dependencies {
    implementation("info.picocli:picocli:4.7.7")
    implementation("tools.jackson.core:jackson-databind:3.3.0")
    implementation("tools.jackson.dataformat:jackson-dataformat-yaml:3.3.0")
    implementation("org.jfree:org.jfree.svg:5.0.7")

    if (projectlibreJar != null) {
        compileOnly(files(projectlibreJar))
        testCompileOnly(files(projectlibreJar))
        testRuntimeOnly(files(projectlibreJar))
    }

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.assertj:assertj-core:3.27.7")
    // checks examples against `librelib schema` (M8); on Jackson 3 like the main code
    testImplementation("com.networknt:json-schema-validator:3.0.9")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial", "-Xlint:-processing"))
}

tasks.named<JavaCompile>("compileJava") {
    doFirst {
        if (projectlibreJar == null) {
            throw GradleException(
                "ProjectLibre 1.9.x not found. Install it, set LIBRELIB_PROJECTLIBRE_HOME, " +
                    "or pass -PprojectlibreJar=<path to projectlibre-*.jar>.\nTried:\n  " +
                    projectlibreLocation.tried().joinToString("\n  ")
            )
        }
    }
}

application {
    mainClass = "librelib.boot.Main"
    applicationName = "librelib"
    applicationDefaultJvmArgs = runtimeJvmArgs
}

tasks.test {
    useJUnitPlatform {
        // ./gradlew test -PskipEngine  → unit tests only
        if (providers.gradleProperty("skipEngine").isPresent) excludeTags("engine")
    }
    jvmArgs(runtimeJvmArgs)
    systemProperty("librelib.projectlibre.jar", projectlibreJar?.absolutePath ?: "")
    // ./gradlew test -PupdateSnapshots  → rewrite the golden snapshots in src/test/resources/expected
    systemProperty("librelib.updateSnapshots", providers.gradleProperty("updateSnapshots").isPresent.toString())
    inputs.dir("examples").withPropertyName("examples")
    // ./gradlew test -PguiCheck: also open the files in the real ProjectLibre GUI (needs a display; see GuiMatchTest)
    systemProperty("librelib.guiCheck", providers.gradleProperty("guiCheck").isPresent.toString())
    val guiRuntime = sourceSets["test"].runtimeClasspath
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dlibrelib.test.guiClasspath=" + guiRuntime.asPath)
    })
    // NewJvm re-runs the CLI in a fresh JVM with the production class path (ProjectLibre not on it).
    val mainRuntime = sourceSets.main.get().runtimeClasspath
    inputs.files(mainRuntime)
    jvmArgumentProviders.add(CommandLineArgumentProvider {
        listOf("-Dlibrelib.test.classpath=" + mainRuntime.asPath)
    })
    testLogging {
        events("skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
