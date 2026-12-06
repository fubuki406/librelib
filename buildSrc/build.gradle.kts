// Compiles the runtime ProjectLibreLocator so the build script uses the same discovery logic
// as the CLI (one source of truth for Windows/Linux path rules).
plugins {
    java
}

sourceSets {
    main {
        java {
            setSrcDirs(listOf("../src/main/java"))
            include("librelib/boot/ProjectLibreLocator.java")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}
