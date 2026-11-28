package net.morphismmc.jabel.gradle;

import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/**
 * Configuration DSL for {@link JabelGradlePlugin} ({@code jabel { ... }}).
 */
public abstract class JabelExtension {

    /**
     * Enables or disables Jabel bytecode lowering (default: {@code true}).
     */
    public abstract Property<Boolean> getEnabled();

    /**
     * Feature module IDs to disable (e.g. {@code "switch-patterns"}, {@code "records"}).
     */
    public abstract SetProperty<String> getDisabledModules();

    /**
     * Preserves {@code PermittedSubclasses} attribute on sealed classes when {@code true}
     * (default: {@code false} for strict v52 Java 8 classfiles).
     */
    public abstract Property<Boolean> getKeepSealedMetadata();

    /**
     * Prints Jabel initialization diagnostics when {@code true} (default: {@code false}).
     */
    public abstract Property<Boolean> getDebug();

    /**
     * Sets {@code options.release = 8} on configured compile tasks when not already specified
     * (default: {@code true}).
     */
    public abstract Property<Boolean> getConfigureRelease8();

    /**
     * Also configures {@code compileTestJava} / {@code testAnnotationProcessor} when {@code true}
     * (default: {@code false}).
     */
    public abstract Property<Boolean> getIncludeTests();

    /**
     * Dependency notation used to resolve {@code jabel-javac-plugin} when {@code jabelCompilerPlugin}
     * has no explicit dependencies.
     */
    public abstract Property<String> getPluginCoordinates();

    /**
     * Synchronizes IntelliJ IDEA and Eclipse source language levels with the active compiler JDK
     * while preserving Java 8 target bytecode when {@code configureRelease8} is enabled (default: {@code true}).
     */
    public abstract Property<Boolean> getConfigureIde();

    /**
     * Optional override for the IDE source language level (e.g. {@code 21} or {@code 25}).
     * When unset, defaults to {@code java.toolchain.languageVersion} or the running JDK major version.
     */
    public abstract Property<Integer> getIdeLanguageLevel();
}
