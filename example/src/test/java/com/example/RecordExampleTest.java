package com.example;

import org.junit.Test;

import java.util.Objects;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class RecordExampleTest {

    @Test(expected = IllegalArgumentException.class)
    public void testCtor() {
        int i = 1_000_000 + 1;
        new RecordExample(i, "yeah", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true);
    }

    @Test
    public void testToString() {
        RecordExample r = new RecordExample(42, "yeah", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true);

        assertEquals(
                "RecordExample[i=42, s=yeah, l=100500, f=0.5, d=5.0, arr=[Ljava.lang.String;@hash, b=true]",
                Objects.toString(r).replaceAll(";@[a-f0-9]+", ";@hash")
        );
    }

    @Test
    public void testToStringWithNulls() {
        RecordExample r = new RecordExample(42, null, 100500, 0.5f, 5d, null, true);

        assertEquals(
                "RecordExample[i=42, s=null, l=100500, f=0.5, d=5.0, arr=null, b=true]",
                Objects.toString(r)
        );
    }

    @Test
    public void testEqualsSame() {
        RecordExample r = new RecordExample(42, null, 100500, 0.5f, 5d, null, true);
        assertEquals(r, r);
    }

    @Test
    public void testEqualsSameValues() {
        String s = "So cool!";
        String[] arr = new String[]{"Hello", "World!"};
        assertEquals(
                new RecordExample(42, s, 100500, 0.5f, 5d, arr, true),
                new RecordExample(42, s, 100500, 0.5f, 5d, arr, true)
        );
    }

    @Test
    public void testEqualsNaNAndNegativeZero() {
        RecordExample a = new RecordExample(1, "x", 2L, Float.NaN, -0.0d, null, false);
        RecordExample b = new RecordExample(1, "x", 2L, Float.NaN, -0.0d, null, false);
        RecordExample c = new RecordExample(1, "x", 2L, Float.NaN, +0.0d, null, false);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
    }

    @Test
    public void testNotEquals() {
        assertNotEquals(
                new RecordExample(42, "l", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true),
                new RecordExample(42, "l", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true)
        );
    }

    @Test
    public void testHashCodeWithDefaults() {
        assertEquals(
                jdkRecordHashCode(RecordExample.DUMMY),
                Objects.hashCode(RecordExample.DUMMY)
        );
    }

    @Test
    public void testHashCode() {
        RecordExample r = new RecordExample(42, "Hi", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true);
        assertEquals(
                jdkRecordHashCode(r),
                Objects.hashCode(r)
        );
    }

    static int jdkRecordHashCode(RecordExample r) {
        int result = Integer.hashCode(r.i());
        result = 31 * result + Objects.hashCode(r.s());
        result = 31 * result + Long.hashCode(r.l());
        result = 31 * result + Float.hashCode(r.f());
        result = 31 * result + Double.hashCode(r.d());
        result = 31 * result + Objects.hashCode(r.arr());
        result = 31 * result + Boolean.hashCode(r.b());
        return result;
    }
}
