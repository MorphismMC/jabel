package net.morphismmc.jabel.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.morphismmc.jabel.log.LogLevel;
import org.junit.jupiter.api.Test;

class JabelConfigTest {

    @Test
    void defaultsAndOptionsParsing() {
        JabelConfig defaults = JabelConfig.parseWithDefault(null);
        assertFalse(defaults.keepSealedMetadata());
        assertEquals(LogLevel.WARN, defaults.logLevel());

        for (LogLevel level : LogLevel.values()) {
            JabelConfig parsed =
                    JabelConfig.parseWithDefault(null, "log=" + level.name().toLowerCase());
            assertEquals(level, parsed.logLevel());
        }

        JabelConfig combined = JabelConfig.parseWithDefault(null, "  ", "keep-sealed-metadata", "log=Trace");
        assertTrue(combined.keepSealedMetadata());
        assertEquals(LogLevel.TRACE, combined.logLevel());
    }

    @Test
    void systemPropertyFallbackAndCliPrecedence() {
        JabelConfig fromProp = JabelConfig.parseWithDefault("debug");
        assertEquals(LogLevel.DEBUG, fromProp.logLevel());

        JabelConfig cliWins = JabelConfig.parseWithDefault("trace", "log=off");
        assertEquals(LogLevel.OFF, cliWins.logLevel());

        String previous = System.getProperty(JabelConfig.LOG_LEVEL_PROPERTY);
        try {
            System.setProperty(JabelConfig.LOG_LEVEL_PROPERTY, "info");
            assertEquals(LogLevel.INFO, JabelConfig.parse().logLevel());
            assertEquals(LogLevel.ERROR, JabelConfig.parse("log=error").logLevel());
        } finally {
            if (previous == null) {
                System.clearProperty(JabelConfig.LOG_LEVEL_PROPERTY);
            } else {
                System.setProperty(JabelConfig.LOG_LEVEL_PROPERTY, previous);
            }
        }
    }

    @Test
    void rejectsInvalidAndRemovedOptions() {
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "debug"));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "debug=true"));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "debug=false"));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "log"));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "log="));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault(null, "log=verbose"));
        assertThrows(IllegalArgumentException.class, () -> JabelConfig.parseWithDefault("invalid-prop"));
    }
}
