package com.example;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ModernFeaturesHotSpot8Test {

    @Test
    public void java9FeaturesWorkOnJava8HotSpot() throws Exception {
        Java9FeaturesExample java9 = new Java9FeaturesExample();
        assertEquals("2:1:", java9.invokePrivateSafeVarargs(Arrays.asList("a", "b"), Arrays.asList("c")));
        java9.upperList.add("hello");
        assertEquals(Arrays.asList("HELLO"), java9.upperList);
        boolean[] twr = java9.effectivelyFinalTryWithResources();
        assertTrue(twr[0]);
        assertTrue(twr[1]);

        Java9FeaturesExample.WithPrivateMethods impl = new Java9FeaturesExample.WithPrivateMethods() {};
        assertEquals(45, impl.compute(5));
        assertEquals(28, impl.computeWithMethodRefs(5));
        assertEquals(21, Java9FeaturesExample.WithPrivateMethods.computeStatic(7));
        assertEquals("long:hello", impl.patternSwitchInInterface("hello"));
        assertEquals("short:hi", impl.patternSwitchInInterface("hi"));
        assertEquals("other", impl.patternSwitchInInterface(null));

        Java9FeaturesExample.SubPrivateInterface sub = new Java9FeaturesExample.SubPrivateInterface() {};
        // SubPrivateInterface.secretOffset() (500) + Parent.compute(5) (45) = 545 (must not collide!)
        assertEquals(545, sub.subCompute(5));
    }

    @Test
    public void java10To15FeaturesWorkOnJava8HotSpot() {
        Java10FeaturesExample java10 = new Java10FeaturesExample();
        assertEquals("4:42:20", java10.varExamples());

        Java11FeaturesExample java11 = new Java11FeaturesExample();
        assertEquals("helloworld", java11.concat.apply("hello", "world"));
        assertEquals(Integer.valueOf(7), java11.add.apply(3, 4));

        Java14FeaturesExample java14 = new Java14FeaturesExample();
        assertEquals("weekend", java14.switchMultipleLabels(Java14FeaturesExample.Day.SAT));
        assertEquals("weekday", java14.switchMultipleLabels(Java14FeaturesExample.Day.WED));
        assertEquals("monday", java14.switchRule(Java14FeaturesExample.Day.MON));
        assertEquals(2, java14.switchExpressionWithYield(Java14FeaturesExample.Day.WED));
        assertEquals("Saturday", java14.statementSwitchWithArrow(Java14FeaturesExample.Day.SAT));
        assertEquals("Passed!", java14.noDefaultInjectedCase(16));
        int[] arr = java14.asArrayElements(1, 3);
        assertEquals(10, arr[0]);
        assertEquals(0, arr[1]);
        assertEquals("got-A", java14.chained("test"));
        assertEquals("got-B", java14.chained("other"));
        assertEquals(3, java14.asMethodArgument(2));

        Java15FeaturesExample java15 = new Java15FeaturesExample();
        assertEquals("Hello\nWorld\n", java15.basic.replace("\r\n", "\n"));
        assertTrue(java15.json.contains("\"value\": 42"));
        assertTrue(java15.withTrailingSpace.replace("\r\n", "\n").contains("Line with space  \n"));
        assertEquals("Single line", java15.lineContinuation);
        assertEquals("Name: Alice\nAge: 25\n", java15.formatted.replace("\r\n", "\n"));
    }

    @Test
    public void java16And17FeaturesWorkOnJava8HotSpot() {
        assertEquals(50, Java16FeaturesExample.patternMatchingInstanceof("hello"));
        assertEquals(2, Java16FeaturesExample.patternMatchingInstanceof("hi"));
        assertEquals(-1, Java16FeaturesExample.patternMatchingInstanceof(123));
        assertEquals(4, Java16FeaturesExample.inlinePatternMatching("test"));
        assertEquals(99, Java16FeaturesExample.inlinePatternMatching(99));
        assertEquals(2, Java16FeaturesExample.reifiableTypesInstanceof(Arrays.asList("a", "b")));
        assertEquals(-1, Java16FeaturesExample.reifiableTypesInstanceof("nope"));
        assertEquals("<OK:abc>", Java16FeaturesExample.localInterfaceAndEnum("abc"));

        Java16FeaturesExample.AllPrimitives a = new Java16FeaturesExample.AllPrimitives(
                (byte) 1, (short) 2, 'C', 4, 5L, 1.5f, 2.5d, true
        );
        Java16FeaturesExample.AllPrimitives b = new Java16FeaturesExample.AllPrimitives(
                (byte) 1, (short) 2, 'C', 4, 5L, 1.5f, 2.5d, true
        );
        assertEquals("1:2:C:4:5:1.5:2.5:true", a.summary());
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertEquals("abc#9", new Java16FeaturesExample.CustomToStringRecord(9, "abc").toString());

        Java16FeaturesExample.Point p = new Java16FeaturesExample.Point(3, 4);
        assertEquals(3, p.x());
        assertEquals(4, p.y());
        assertEquals("Earth", Java16FeaturesExample.Person.PLANET);
        assertEquals(new Java16FeaturesExample.Pair<String, Integer>("k", 1),
                new Java16FeaturesExample.Pair<String, Integer>("k", 1));

        Java16FeaturesExample.MultipleTypes m1 = new Java16FeaturesExample.MultipleTypes(
                true, (byte) 1, (short) 2, 3, 4L, 1.0f, 2.0d, "x", p
        );
        Java16FeaturesExample.MultipleTypes m2 = new Java16FeaturesExample.MultipleTypes(
                true, (byte) 1, (short) 2, 3, 4L, 1.0f, 2.0d, "x", p
        );
        assertNotEquals(m1, m2);
        assertEquals("different string: x", m1.str());

        Java17FeaturesExample java17 = new Java17FeaturesExample();
        Java17FeaturesExample.Circle circle = java17.new Circle();
        assertEquals("Circle", circle.getName());
        assertEquals("Square", circle.test());
        Java17FeaturesExample.SpecialRectangle special = java17.new SpecialRectangle();
        assertEquals("Rectangle", special.getName());
        assertEquals(3.14 * 2.0 + 3.14 / 2.0, java17.strictMethod(3.14, 2.0), 1e-9);
    }

    @Test
    public void java21FeaturesAndPr188EdgeCasesWorkOnJava8HotSpot() {
        assertEquals("starting", Java21FeaturesExample.InitDeadlockTest.MSG);

        assertEquals("none", Java21FeaturesExample.describe(null));
        assertEquals("invalid-circle", Java21FeaturesExample.describe(new Java21FeaturesExample.Circle(0)));
        assertEquals("circle:5", Java21FeaturesExample.describe(new Java21FeaturesExample.Circle(5)));
        assertEquals("square:4", Java21FeaturesExample.describe(new Java21FeaturesExample.Rect(4, 4)));
        assertEquals("rect:3x7", Java21FeaturesExample.describe(new Java21FeaturesExample.Rect(3, 7)));
        assertEquals("top-grade", Java21FeaturesExample.describe(Java21FeaturesExample.Grade.HIGH));
        assertEquals("grade:LOW", Java21FeaturesExample.describe(Java21FeaturesExample.Grade.LOW));
        assertEquals("unknown:abc", Java21FeaturesExample.describe("abc"));

        assertEquals(0, Java21FeaturesExample.gradeScore(null));
        assertEquals(1, Java21FeaturesExample.gradeScore(Java21FeaturesExample.Grade.LOW));
        assertEquals(2, Java21FeaturesExample.gradeScore(Java21FeaturesExample.Grade.MEDIUM));
        assertEquals(3, Java21FeaturesExample.gradeScore(Java21FeaturesExample.Grade.HIGH));

        assertEquals("weekend", Java21FeaturesExample.enumWithNullAndPattern(Java21FeaturesExample.Day.SAT));
        assertEquals("weekend", Java21FeaturesExample.enumWithNullAndPattern(Java21FeaturesExample.Day.SUN));
        assertEquals("<unknown>", Java21FeaturesExample.enumWithNullAndPattern(null));
        assertEquals("weekday", Java21FeaturesExample.enumWithNullAndPattern(Java21FeaturesExample.Day.MON));

        assertEquals("hello", Java21FeaturesExample.caseNull("hello"));
        assertEquals("null", Java21FeaturesExample.caseNull(null));
        assertEquals("null or default", Java21FeaturesExample.caseNullWithDefault(null));

        assertEquals("Monday?", Java21FeaturesExample.mixedCaseType(Java21FeaturesExample.Day.MON));
        assertEquals("Other", Java21FeaturesExample.mixedCaseType("hi"));
        try {
            Java21FeaturesExample.mixedCaseType(new Java21FeaturesExample.Point(150, 2));
            fail("Expected fall-through RuntimeException");
        } catch (RuntimeException expected) {
            assertEquals("null-or-far", expected.getMessage());
        }

        assertEquals("Int", Java21FeaturesExample.patternSwitchClass(Integer.class));
        assertEquals("Class: java.lang.String", Java21FeaturesExample.patternSwitchClass(String.class));
        assertEquals("empty", Java21FeaturesExample.patternSwitchWithGuard(""));
        assertEquals("short", Java21FeaturesExample.patternSwitchWithGuard("hi"));
        assertEquals("long-a", Java21FeaturesExample.patternSwitchWithGuard("abcdef"));
        assertEquals("string array:2", Java21FeaturesExample.patternSwitchWithGuard(new String[]{"a", "b"}));
        assertEquals("int array:3", Java21FeaturesExample.patternSwitchWithGuard(new int[]{1, 2, 3}));

        assertEquals("String+Float: s2.5", Java21FeaturesExample.nestedSwitch("s", Float.valueOf(2.5f)));
        assertEquals(3, Java21FeaturesExample.inMethod("abcdef"));
        assertTrue(Java21FeaturesExample.switchInIf("hi"));
        assertFalse(Java21FeaturesExample.switchInIf(null));

        assertEquals(0, Java21FeaturesExample.recordPatternSwitchStatement(new Java21FeaturesExample.Point(0, 0)));
        assertEquals(7, Java21FeaturesExample.recordPatternSwitchStatement(new Java21FeaturesExample.Point(3, 4)));
        assertEquals(4, Java21FeaturesExample.recordPatternSwitchStatement(
                new Java21FeaturesExample.GeoShape("quad", null)));

        Java21FeaturesExample.Outer outer = new Java21FeaturesExample.Outer(
                new Java21FeaturesExample.Mid(new Java21FeaturesExample.Leaf(88))
        );
        assertEquals(
                "<ok=yes|leaf=88>",
                Java21FeaturesExample.deepPattern(outer, new Java21FeaturesExample.Result.Ok<String>("yes"))
        );
        assertEquals(
                "<fail=no|char=A>",
                Java21FeaturesExample.deepPattern(Character.valueOf('A'), new Java21FeaturesExample.Result.Fail<String>("no"))
        );

        assertEquals(42, Java21FeaturesExample.extractKeep(new Java21FeaturesExample.Box(42, "ignored")));
        assertEquals(-1, Java21FeaturesExample.extractKeep("other"));
        assertEquals(5, Java21FeaturesExample.unconditionalPattern("hello"));

        try {
            Java21FeaturesExample.triggerMatchFailure(new Java21FeaturesExample.FailingRecord(1));
            fail("Expected IllegalStateException lowered from MatchException");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getCause() instanceof IllegalArgumentException);
        }
    }

    @Test
    public void java22UnnamedVariablesWorkOnJava8HotSpot() throws Exception {
        assertEquals(42, Java22FeaturesExample.extractKeep(new Java22FeaturesExample.Box(42, "ignored")));
        assertEquals(-1, Java22FeaturesExample.extractKeep("other"));
        // 2 (for-each) + 1 + 10 (basic for) + 10 (TWR) + 12 (lambda) + 5/8 (switch) = 40 / 43
        assertEquals(40, Java22FeaturesExample.sumAllUnnamed(
                Arrays.asList("a", "b"), new Java22FeaturesExample.Single(1)));
        assertEquals(43, Java22FeaturesExample.sumAllUnnamed(
                Arrays.asList("a", "b"), new Java22FeaturesExample.Pair(1, 2)));
    }

    @Test
    public void java25FlexibleConstructorsAndPrimitivePatternsWorkOnJava8HotSpot() {
        assertTrue(Java25FeaturesExample.SealedParent.create() instanceof Java25FeaturesExample.SealedParent);

        Java25FeaturesExample.Child ok = new Java25FeaturesExample.Child(6);
        assertEquals(11, ok.baseValue);
        assertEquals(22, ok.childTag);
        assertTrue(ok.valid);

        Java25FeaturesExample.Child small = new Java25FeaturesExample.Child(1);
        assertEquals(6, small.baseValue);
        assertEquals(12, small.childTag);
        assertFalse(small.valid);

        Java25FeaturesExample.Child parsedOk = new Java25FeaturesExample.Child("7");
        assertEquals(7, parsedOk.baseValue);
        assertEquals(70, parsedOk.childTag);
        assertTrue(parsedOk.valid);

        Java25FeaturesExample.Child parsedBad = new Java25FeaturesExample.Child("nope");
        assertEquals(0, parsedBad.baseValue);
        assertEquals(-1, parsedBad.childTag);
        assertFalse(parsedBad.valid);

        Java25FeaturesExample.Child delegated = new Java25FeaturesExample.Child(4, true);
        assertEquals(11, delegated.baseValue);
        assertEquals(22, delegated.childTag);
        assertTrue(delegated.valid);

        try {
            new Java25FeaturesExample.Child(-1);
            fail("Expected IllegalArgumentException before super()");
        } catch (IllegalArgumentException expected) {
            assertEquals("raw must be >= 0", expected.getMessage());
        }

        Java25FeaturesExample.ComplexPrologue cp = new Java25FeaturesExample.ComplexPrologue(10);
        assertEquals(20, cp.baseValue);

        Java25FeaturesExample.ManyLocals ml = new Java25FeaturesExample.ManyLocals(10, 4);
        assertEquals(14, ml.baseValue);
        assertEquals("10/4", ml.label);
        assertEquals(2.5d, ml.ratio, 0.0d);

        Java25FeaturesExample.SpoofChild sp1 = new Java25FeaturesExample.SpoofChild(99);
        assertEquals(99, sp1.baseValue);
        assertFalse(sp1.spoofed);
        Java25FeaturesExample.SpoofChild sp2 = new Java25FeaturesExample.SpoofChild(new Object[]{"a"});
        assertEquals(0, sp2.baseValue);
        assertTrue(sp2.spoofed);
        Java25FeaturesExample.SpoofChild sp3 = new Java25FeaturesExample.SpoofChild(new Object[]{Integer.valueOf(77)}, null);
        assertEquals(77, sp3.baseValue);
        assertTrue(sp3.spoofed);
        Java25FeaturesExample.SpoofChild sp4 = new Java25FeaturesExample.SpoofChild("55");
        assertEquals(55, sp4.baseValue);

        Java25FeaturesExample.OuterOwner owner = new Java25FeaturesExample.OuterOwner();
        Java25FeaturesExample.OuterOwner.InnerChild inner = owner.new InnerChild(4);
        assertEquals(12, inner.baseValue);
        assertEquals(13, inner.combined);

        Java25FeaturesExample.FlexibleRecord rec = new Java25FeaturesExample.FlexibleRecord(" hi ");
        assertEquals(2, rec.x());
        assertEquals(20, rec.y());

        // seed=2 -> next=6, tag=12, baseValue=6, anon=3 -> 21
        assertEquals(21, Java25FeaturesExample.runLocalAndAnonymous(2));

        assertEquals("byte:12", Java25FeaturesExample.classifyInt(12));
        assertEquals("short:300", Java25FeaturesExample.classifyInt(300));
        assertEquals("char:40000", Java25FeaturesExample.classifyInt(40000));
        assertEquals("int:100000", Java25FeaturesExample.classifyInt(100000));

        assertEquals("T", Java25FeaturesExample.switchBoolean(true));
        assertEquals("F", Java25FeaturesExample.switchBoolean(false));

        assertEquals("zero", Java25FeaturesExample.switchLong(0L));
        assertEquals("ten-billion", Java25FeaturesExample.switchLong(10_000_000_000L));
        assertEquals("pos-int:50", Java25FeaturesExample.switchLong(50L));
        assertEquals("int:-7", Java25FeaturesExample.switchLong(-7L));
        assertEquals("long:" + Long.MAX_VALUE, Java25FeaturesExample.switchLong(Long.MAX_VALUE));

        assertEquals("neg-zero", Java25FeaturesExample.switchFloat(-0.0f));
        assertEquals("pos-zero", Java25FeaturesExample.switchFloat(+0.0f));
        assertEquals("int:9", Java25FeaturesExample.switchFloat(9.0f));
        assertEquals("float:0.25", Java25FeaturesExample.switchFloat(0.25f));
        assertEquals("float:NaN", Java25FeaturesExample.switchFloat(Float.NaN));

        assertEquals("neg-zero", Java25FeaturesExample.switchDouble(-0.0d));
        assertEquals("pos-zero", Java25FeaturesExample.switchDouble(+0.0d));
        assertEquals("int:15", Java25FeaturesExample.switchDouble(15.0d));
        assertEquals("float:1.5", Java25FeaturesExample.switchDouble(1.5d));
        assertEquals("float:NaN", Java25FeaturesExample.switchDouble(Double.NaN));
        assertEquals("double:0.1", Java25FeaturesExample.switchDouble(0.1d));

        assertEquals("null", Java25FeaturesExample.switchBoxedDouble(null));
        assertEquals("two-half", Java25FeaturesExample.switchBoxedDouble(Double.valueOf(2.5d)));
        assertEquals("int:8", Java25FeaturesExample.switchBoxedDouble(Double.valueOf(8.0d)));
        assertEquals("double:0.1", Java25FeaturesExample.switchBoxedDouble(Double.valueOf(0.1d)));

        assertEquals("weekend", Java25FeaturesExample.floatSwitchWithNullAndGuardMutation(Float.valueOf(6.0f)));
        assertEquals("<unknown>", Java25FeaturesExample.floatSwitchWithNullAndGuardMutation(null));
        assertEquals("weekday", Java25FeaturesExample.floatSwitchWithNullAndGuardMutation(Float.valueOf(3.0f)));
        assertEquals("10.0 ", Java25FeaturesExample.floatSwitchWithNullAndGuardMutation(Float.valueOf(-2.5f)));
        assertEquals("<not a day>", Java25FeaturesExample.floatSwitchWithNullAndGuardMutation(Float.valueOf(9.0f)));
    }

    @Test
    public void compactSourceFilesAndFlexibleMainsWorkOnJava8HotSpot() throws Exception {
        Java25FeaturesExample.InstanceMainEntry.main(new String[0]);
        assertEquals("instance-main", Java25FeaturesExample.InstanceMainEntry.last);

        Java25FeaturesExample.StaticNoArgMainEntry.main(new String[0]);
        assertEquals("static-no-arg", Java25FeaturesExample.StaticNoArgMainEntry.last);

        Java25FeaturesExample.PackagePrivateMainArgsEntry.main(new String[]{"a", "b"});
        assertEquals("pkg-args:2", Java25FeaturesExample.PackagePrivateMainArgsEntry.last);

        Class<?> compactClass = Class.forName("CompactMainExample");
        Method bridgeMain = compactClass.getMethod("main", String[].class);
        bridgeMain.setAccessible(true);
        bridgeMain.invoke(null, (Object) new String[0]);
        Field resultField = compactClass.getDeclaredField("lastResult");
        resultField.setAccessible(true);
        assertEquals("compact:v25:1", resultField.get(null));
    }
}
