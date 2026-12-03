package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ModernSyntaxTest {

    @Test
    void java9FrontendFeaturesWork() throws Exception {
        var fixture = new ModernSyntaxFixture();
        assertEquals("2:1:", fixture.invokePrivateSafeVarargs(Arrays.asList("a", "b"), Arrays.asList("c")));
        fixture.upperList.add("hello");
        assertEquals(Arrays.asList("HELLO"), fixture.upperList);

        var twr = fixture.effectivelyFinalTryWithResources();
        assertTrue(twr[0]);
        assertTrue(twr[1]);
    }

    @Test
    void varAndLambdaVarWork() {
        var fixture = new ModernSyntaxFixture();
        assertEquals("4:42:20", fixture.varExamples());
        assertEquals("helloworld", fixture.concat.apply("hello", "world"));
        assertEquals(7, fixture.add.apply(3, 4));
    }

    @Test
    void switchExpressionsWork() {
        var fixture = new ModernSyntaxFixture();
        assertEquals("weekend", fixture.switchMultipleLabels(ModernSyntaxFixture.Day.SAT));
        assertEquals("weekday", fixture.switchMultipleLabels(ModernSyntaxFixture.Day.WED));
        assertEquals("monday", fixture.switchRule(ModernSyntaxFixture.Day.MON));
        assertEquals(2, fixture.switchExpressionWithYield(ModernSyntaxFixture.Day.WED));
        assertEquals("Saturday", fixture.statementSwitchWithArrow(ModernSyntaxFixture.Day.SAT));
        assertEquals("Passed!", fixture.noDefaultInjectedCase(16));

        var arr = fixture.asArrayElements(1, 3);
        assertEquals(10, arr[0]);
        assertEquals(0, arr[1]);

        assertEquals("got-A", fixture.chainedSwitch("test"));
        assertEquals("got-B", fixture.chainedSwitch("other"));
        assertEquals(3, fixture.asMethodArgument(2));
    }

    @Test
    void textBlocksWork() {
        var fixture = new ModernSyntaxFixture();
        assertEquals("Hello\nWorld\n", fixture.basicTextBlock.replace("\r\n", "\n"));
        assertTrue(fixture.jsonTextBlock.contains("\"value\": 42"));
        assertTrue(fixture.trailingSpaceTextBlock.replace("\r\n", "\n").contains("Line with space  \n"));
        assertEquals("Single line", fixture.lineContinuationTextBlock);
        assertEquals("Name: Alice\nAge: 25\n", fixture.formattedTextBlock.replace("\r\n", "\n"));
    }

    @Test
    void instanceofPatternsLocalTypesNestmatesAndStrictfpWork() {
        assertEquals(50, ModernSyntaxFixture.patternMatchingInstanceof("hello"));
        assertEquals(2, ModernSyntaxFixture.patternMatchingInstanceof("hi"));
        assertEquals(-1, ModernSyntaxFixture.patternMatchingInstanceof(123));
        assertEquals(4, ModernSyntaxFixture.inlinePatternMatching("test"));
        assertEquals(99, ModernSyntaxFixture.inlinePatternMatching(99));
        assertEquals(2, ModernSyntaxFixture.reifiableTypesInstanceof(Arrays.asList("a", "b")));
        assertEquals(-1, ModernSyntaxFixture.reifiableTypesInstanceof("nope"));
        assertEquals("<OK:abc>", ModernSyntaxFixture.localInterfaceAndEnum("abc"));

        var fixture = new ModernSyntaxFixture();
        assertEquals(3.14 * 2.0 + 3.14 / 2.0, fixture.strictMethod(3.14, 2.0), 1e-9);
        assertEquals("nested-static", ModernSyntaxFixture.Inner.StaticNested.tag());
        assertEquals(2, ModernSyntaxFixture.Inner.staticMethodInsideInner());
        assertEquals("outer-secret", fixture.new Inner().accessOuterPrivate());
    }
}
