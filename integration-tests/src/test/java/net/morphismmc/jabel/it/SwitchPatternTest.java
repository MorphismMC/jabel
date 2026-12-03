package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwitchPatternTest {

    @Test
    void enumInitAndGuardedPatternSwitchesWork() {
        assertEquals("starting", SwitchPatternFixture.InitDeadlockTest.MSG);

        assertEquals("none", SwitchPatternFixture.describe(null));
        assertEquals("invalid-circle", SwitchPatternFixture.describe(new SwitchPatternFixture.Circle(0)));
        assertEquals("circle:5", SwitchPatternFixture.describe(new SwitchPatternFixture.Circle(5)));
        assertEquals("square:4", SwitchPatternFixture.describe(new SwitchPatternFixture.Rect(4, 4)));
        assertEquals("rect:3x7", SwitchPatternFixture.describe(new SwitchPatternFixture.Rect(3, 7)));
        assertEquals("top-grade", SwitchPatternFixture.describe(SwitchPatternFixture.Grade.HIGH));
        assertEquals("grade:LOW", SwitchPatternFixture.describe(SwitchPatternFixture.Grade.LOW));
        assertEquals("unknown:abc", SwitchPatternFixture.describe("abc"));

        assertEquals(0, SwitchPatternFixture.gradeScore(null));
        assertEquals(1, SwitchPatternFixture.gradeScore(SwitchPatternFixture.Grade.LOW));
        assertEquals(2, SwitchPatternFixture.gradeScore(SwitchPatternFixture.Grade.MEDIUM));
        assertEquals(3, SwitchPatternFixture.gradeScore(SwitchPatternFixture.Grade.HIGH));

        assertEquals("weekend", SwitchPatternFixture.enumWithNullAndPattern(SwitchPatternFixture.Day.SAT));
        assertEquals("weekend", SwitchPatternFixture.enumWithNullAndPattern(SwitchPatternFixture.Day.SUN));
        assertEquals("<unknown>", SwitchPatternFixture.enumWithNullAndPattern(null));
        assertEquals("weekday", SwitchPatternFixture.enumWithNullAndPattern(SwitchPatternFixture.Day.MON));
    }

    @Test
    void caseNullFallThroughNestedAndExpressionSwitchesWork() {
        assertEquals("hello", SwitchPatternFixture.caseNull("hello"));
        assertEquals("null", SwitchPatternFixture.caseNull(null));
        assertEquals("null or default", SwitchPatternFixture.caseNullWithDefault(null));

        assertEquals("Monday?", SwitchPatternFixture.mixedCaseType(SwitchPatternFixture.Day.MON));
        assertEquals("Other", SwitchPatternFixture.mixedCaseType("hi"));
        var fallThrough = assertThrows(
                RuntimeException.class,
                () -> SwitchPatternFixture.mixedCaseType(new SwitchPatternFixture.Point(150, 2)));
        assertEquals("null-or-far", fallThrough.getMessage());

        assertEquals("Int", SwitchPatternFixture.patternSwitchClass(Integer.class));
        assertEquals("Class: java.lang.String", SwitchPatternFixture.patternSwitchClass(String.class));
        assertEquals("empty", SwitchPatternFixture.patternSwitchWithGuard(""));
        assertEquals("short", SwitchPatternFixture.patternSwitchWithGuard("hi"));
        assertEquals("long-a", SwitchPatternFixture.patternSwitchWithGuard("abcdef"));
        assertEquals("string array:2", SwitchPatternFixture.patternSwitchWithGuard(new String[]{"a", "b"}));
        assertEquals("int array:3", SwitchPatternFixture.patternSwitchWithGuard(new int[]{1, 2, 3}));

        assertEquals("String+Float: s2.5", SwitchPatternFixture.nestedSwitch("s", 2.5f));
        assertEquals(3, SwitchPatternFixture.inMethod("abcdef"));
        assertTrue(SwitchPatternFixture.switchInIf("hi"));
        assertFalse(SwitchPatternFixture.switchInIf(null));
    }

    @Test
    void recordPatternsDeepNestingAndMatchExceptionLoweringWork() {
        assertEquals(0, SwitchPatternFixture.recordPatternSwitchStatement(new SwitchPatternFixture.Point(0, 0)));
        assertEquals(7, SwitchPatternFixture.recordPatternSwitchStatement(new SwitchPatternFixture.Point(3, 4)));
        assertEquals(
                4,
                SwitchPatternFixture.recordPatternSwitchStatement(
                        new SwitchPatternFixture.GeoShape("quad", null)));

        var outer = new SwitchPatternFixture.Outer(
                new SwitchPatternFixture.Mid(new SwitchPatternFixture.Leaf(88)));
        assertEquals(
                "<ok=yes|leaf=88>",
                SwitchPatternFixture.deepPattern(outer, new SwitchPatternFixture.Result.Ok<>("yes")));
        assertEquals(
                "<fail=no|char=A>",
                SwitchPatternFixture.deepPattern('A', new SwitchPatternFixture.Result.Fail<>("no")));

        assertEquals(42, SwitchPatternFixture.extractKeep(new SwitchPatternFixture.Box(42, "ignored")));
        assertEquals(-1, SwitchPatternFixture.extractKeep("other"));
        assertEquals(5, SwitchPatternFixture.unconditionalPattern("hello"));

        var lowered = assertThrows(
                IllegalStateException.class,
                () -> SwitchPatternFixture.triggerMatchFailure(new SwitchPatternFixture.FailingRecord(1)));
        assertInstanceOf(IllegalArgumentException.class, lowered.getCause());
    }
}
