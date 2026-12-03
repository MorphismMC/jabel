package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PrimitivePatternTest {

    @Test
    void primitiveInstanceofAndSwitchPatternsWork() {
        assertEquals("byte:12", PrimitivePatternFixture.classifyInt(12));
        assertEquals("short:300", PrimitivePatternFixture.classifyInt(300));
        assertEquals("char:40000", PrimitivePatternFixture.classifyInt(40000));
        assertEquals("int:100000", PrimitivePatternFixture.classifyInt(100000));

        assertEquals("T", PrimitivePatternFixture.switchBoolean(true));
        assertEquals("F", PrimitivePatternFixture.switchBoolean(false));

        assertEquals("zero", PrimitivePatternFixture.switchLong(0L));
        assertEquals("ten-billion", PrimitivePatternFixture.switchLong(10_000_000_000L));
        assertEquals("pos-int:50", PrimitivePatternFixture.switchLong(50L));
        assertEquals("int:-7", PrimitivePatternFixture.switchLong(-7L));
        assertEquals("long:" + Long.MAX_VALUE, PrimitivePatternFixture.switchLong(Long.MAX_VALUE));
    }

    @Test
    void floatingPointBoxedAndGuardedPrimitiveSwitchesWork() {
        assertEquals("neg-zero", PrimitivePatternFixture.switchFloat(-0.0f));
        assertEquals("pos-zero", PrimitivePatternFixture.switchFloat(+0.0f));
        assertEquals("int:9", PrimitivePatternFixture.switchFloat(9.0f));
        assertEquals("float:0.25", PrimitivePatternFixture.switchFloat(0.25f));
        assertEquals("float:NaN", PrimitivePatternFixture.switchFloat(Float.NaN));

        assertEquals("neg-zero", PrimitivePatternFixture.switchDouble(-0.0d));
        assertEquals("pos-zero", PrimitivePatternFixture.switchDouble(+0.0d));
        assertEquals("int:15", PrimitivePatternFixture.switchDouble(15.0d));
        assertEquals("float:1.5", PrimitivePatternFixture.switchDouble(1.5d));
        assertEquals("float:NaN", PrimitivePatternFixture.switchDouble(Double.NaN));
        assertEquals("double:0.1", PrimitivePatternFixture.switchDouble(0.1d));

        assertEquals("null", PrimitivePatternFixture.switchBoxedDouble(null));
        assertEquals("two-half", PrimitivePatternFixture.switchBoxedDouble(2.5d));
        assertEquals("int:8", PrimitivePatternFixture.switchBoxedDouble(8.0d));
        assertEquals("double:0.1", PrimitivePatternFixture.switchBoxedDouble(0.1d));

        assertEquals("weekend", PrimitivePatternFixture.floatSwitchWithNullAndGuardMutation(6.0f));
        assertEquals("<unknown>", PrimitivePatternFixture.floatSwitchWithNullAndGuardMutation(null));
        assertEquals("weekday", PrimitivePatternFixture.floatSwitchWithNullAndGuardMutation(3.0f));
        assertEquals("10.0 ", PrimitivePatternFixture.floatSwitchWithNullAndGuardMutation(-2.5f));
        assertEquals("<not a day>", PrimitivePatternFixture.floatSwitchWithNullAndGuardMutation(9.0f));
    }
}
