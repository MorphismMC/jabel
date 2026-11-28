package net.morphismmc.jabel.maven;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies {@link MavenCompilerConfigurator#REQUIRED_ADD_OPENS} stays in sync with the canonical
 * list in {@code net.morphismmc.jabel.javac.JavacInternals#REQUIRED_ADD_OPENS} inside the
 * shaded {@code jabel-javac-plugin} JAR.
 */
class AddOpensParityTest {

    @Test
    void addOpensMatchJavacPluginCanonicalList() throws Exception {
        Path pluginJar = Path.of(System.getProperty("jabel.plugin.jar"));
        assertTrue(Files.isRegularFile(pluginJar), "jabel.plugin.jar not found: " + pluginJar);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{pluginJar.toUri().toURL()}, null)) {
            Class<?> internals = Class.forName(
                    "net.morphismmc.jabel.javac.JavacInternals", false, loader);
            Field field = internals.getDeclaredField("REQUIRED_ADD_OPENS");
            field.setAccessible(true);
            assertEquals(MavenCompilerConfigurator.REQUIRED_ADD_OPENS, List.of((String[]) field.get(null)));
        }
    }
}
