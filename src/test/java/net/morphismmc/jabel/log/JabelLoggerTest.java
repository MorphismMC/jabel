package net.morphismmc.jabel.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class JabelLoggerTest {

    private record RecordedMessage(LogLevel level, String message) {}

    @Test
    void logLevelParsingAndOrdering() {
        assertSame(LogLevel.WARN, LogLevel.DEFAULT);
        assertSame(LogLevel.OFF, LogLevel.parse("off"));
        assertSame(LogLevel.ERROR, LogLevel.parse(" ERROR "));
        assertSame(LogLevel.WARN, LogLevel.parse("Warn"));
        assertSame(LogLevel.INFO, LogLevel.parse("info"));
        assertSame(LogLevel.DEBUG, LogLevel.parse("DEBUG"));
        assertSame(LogLevel.TRACE, LogLevel.parse("trace"));

        assertThrows(IllegalArgumentException.class, () -> LogLevel.parse(""));
        assertThrows(IllegalArgumentException.class, () -> LogLevel.parse("verbose"));

        assertFalse(LogLevel.OFF.isEnabled(LogLevel.OFF));
        assertFalse(LogLevel.OFF.isEnabled(LogLevel.ERROR));
        assertFalse(LogLevel.TRACE.isEnabled(LogLevel.OFF));

        assertTrue(LogLevel.WARN.isEnabled(LogLevel.ERROR));
        assertTrue(LogLevel.WARN.isEnabled(LogLevel.WARN));
        assertFalse(LogLevel.WARN.isEnabled(LogLevel.INFO));

        assertTrue(LogLevel.TRACE.isEnabled(LogLevel.DEBUG));
        assertTrue(LogLevel.TRACE.isEnabled(LogLevel.TRACE));
    }

    @Test
    void prefixesAndLevelFiltering() {
        List<RecordedMessage> recorded = new ArrayList<>();
        JabelLogger logger = new JabelLogger(LogLevel.INFO, (lvl, msg) -> recorded.add(new RecordedMessage(lvl, msg)));

        assertSame(LogLevel.INFO, logger.level());
        assertTrue(logger.isEnabled(LogLevel.ERROR));
        assertTrue(logger.isEnabled(LogLevel.WARN));
        assertTrue(logger.isEnabled(LogLevel.INFO));
        assertFalse(logger.isEnabled(LogLevel.DEBUG));
        assertFalse(logger.isEnabled(LogLevel.TRACE));

        logger.error("err");
        logger.warn("wrn");
        logger.info("inf");
        logger.debug("dbg");
        logger.trace("trc");

        assertEquals(
                List.of(
                        new RecordedMessage(LogLevel.ERROR, "[jabel] err"),
                        new RecordedMessage(LogLevel.WARN, "[jabel] wrn"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] inf")),
                recorded);

        recorded.clear();
        JabelLogger traceLogger =
                new JabelLogger(LogLevel.TRACE, (lvl, msg) -> recorded.add(new RecordedMessage(lvl, msg)));
        traceLogger.debug("dbg");
        traceLogger.trace("trc");
        assertEquals(
                List.of(
                        new RecordedMessage(LogLevel.DEBUG, "[jabel] [DEBUG] dbg"),
                        new RecordedMessage(LogLevel.TRACE, "[jabel] [TRACE] trc")),
                recorded);
    }

    @Test
    void noopLoggerIsSilent() {
        JabelLogger noop = JabelLogger.noop();
        assertSame(LogLevel.OFF, noop.level());
        assertFalse(noop.isEnabled(LogLevel.ERROR));
        AtomicBoolean invoked = new AtomicBoolean(false);
        noop.log(LogLevel.ERROR, () -> {
            invoked.set(true);
            return "boom";
        });
        assertFalse(invoked.get());
    }

    @Test
    void lazySuppliersAreNotEvaluatedWhenDisabled() {
        List<RecordedMessage> recorded = new ArrayList<>();
        JabelLogger logger = new JabelLogger(LogLevel.WARN, (lvl, msg) -> recorded.add(new RecordedMessage(lvl, msg)));

        AtomicBoolean infoCalled = new AtomicBoolean(false);
        AtomicBoolean debugCalled = new AtomicBoolean(false);
        AtomicBoolean traceCalled = new AtomicBoolean(false);

        logger.log(LogLevel.INFO, () -> {
            infoCalled.set(true);
            return "info";
        });
        logger.log(LogLevel.DEBUG, () -> {
            debugCalled.set(true);
            return "debug";
        });
        logger.log(LogLevel.TRACE, () -> {
            traceCalled.set(true);
            return "trace";
        });

        assertFalse(infoCalled.get());
        assertFalse(debugCalled.get());
        assertFalse(traceCalled.get());
        assertTrue(recorded.isEmpty());

        AtomicBoolean warnCalled = new AtomicBoolean(false);
        logger.log(LogLevel.WARN, () -> {
            warnCalled.set(true);
            return "warn-msg";
        });
        assertTrue(warnCalled.get());
        assertEquals(List.of(new RecordedMessage(LogLevel.WARN, "[jabel] warn-msg")), recorded);
    }

    @Test
    void placeholderFormattingEdgeCases() {
        List<RecordedMessage> recorded = new ArrayList<>();
        JabelLogger logger = new JabelLogger(LogLevel.TRACE, (lvl, msg) -> recorded.add(new RecordedMessage(lvl, msg)));

        logger.info("zero={}", 0);
        logger.info("pair=({}, {})", "a", null);
        logger.info("triple={}-{}-{}", 1, 2, 3);
        logger.info("varargs={},{},{},{}", 1, 2, 3, 4);
        logger.info("escaped=\\{} real={}", "X");
        logger.info("double=\\\\{} end", "Y");
        logger.info("arrays={} {}", new int[] {1, 2}, new Object[] {"p", new String[] {"q"}});
        logger.info("extra-args={}", "only-one", "ignored");
        logger.info("missing-args={}-{}", "first");

        assertEquals(
                List.of(
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] zero=0"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] pair=(a, null)"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] triple=1-2-3"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] varargs=1,2,3,4"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] escaped={} real=X"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] double=\\Y end"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] arrays=[1, 2] [p, [q]]"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] extra-args=only-one"),
                        new RecordedMessage(LogLevel.INFO, "[jabel] [INFO] missing-args=first-{}")),
                recorded);
    }

    @Test
    void throwableFormattingDependsOnDebugThresholdAndPlaceholderConsumption() {
        IllegalStateException boom = new IllegalStateException("kaboom");

        List<RecordedMessage> warnOut = new ArrayList<>();
        JabelLogger warnLogger =
                new JabelLogger(LogLevel.WARN, (lvl, msg) -> warnOut.add(new RecordedMessage(lvl, msg)));
        warnLogger.warn("step {} failed", "init", boom);
        warnLogger.warn("inline={} failed", boom, "ignored");
        warnLogger.warn("escaped \\{}", boom);
        warnLogger.error("direct", boom);

        assertEquals(4, warnOut.size());
        assertEquals(
                "[jabel] step init failed (java.lang.IllegalStateException: kaboom)",
                warnOut.get(0).message());
        assertEquals(
                "[jabel] inline=java.lang.IllegalStateException: kaboom failed",
                warnOut.get(1).message());
        assertEquals(
                "[jabel] escaped {} (java.lang.IllegalStateException: kaboom)",
                warnOut.get(2).message());
        assertEquals(
                "[jabel] direct (java.lang.IllegalStateException: kaboom)",
                warnOut.get(3).message());
        assertFalse(warnOut.get(0).message().contains("\n"));

        List<RecordedMessage> debugOut = new ArrayList<>();
        JabelLogger debugLogger =
                new JabelLogger(LogLevel.DEBUG, (lvl, msg) -> debugOut.add(new RecordedMessage(lvl, msg)));
        debugLogger.warn("step {} failed", "init", boom);
        debugLogger.debug("detail", boom);

        assertEquals(2, debugOut.size());
        assertTrue(debugOut.get(0)
                .message()
                .startsWith("[jabel] step init failed\njava.lang.IllegalStateException: kaboom"));
        assertTrue(debugOut.get(0).message().contains("at net.morphismmc.jabel.log.JabelLoggerTest"));
        assertFalse(debugOut.get(0).message().contains("\r"));
        assertTrue(debugOut.get(1)
                .message()
                .startsWith("[jabel] [DEBUG] detail\njava.lang.IllegalStateException: kaboom"));
    }
}
