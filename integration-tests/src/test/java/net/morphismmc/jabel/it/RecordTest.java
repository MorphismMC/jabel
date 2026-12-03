package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Objects;
import org.junit.jupiter.api.Test;

class RecordTest {

    @Test
    void compactConstructorValidation() {
        int tooBig = 1_000_000 + 1;
        assertThrows(
                IllegalArgumentException.class,
                () -> new RecordFixture(tooBig, "yeah", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true));
    }

    @Test
    void toStringMatchesJdkFormat() {
        var r = new RecordFixture(42, "yeah", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true);
        assertEquals(
                "RecordFixture[i=42, s=yeah, l=100500, f=0.5, d=5.0, arr=[Ljava.lang.String;@hash, b=true]",
                Objects.toString(r).replaceAll(";@[a-f0-9]+", ";@hash"));

        var withNulls = new RecordFixture(42, null, 100500, 0.5f, 5d, null, true);
        assertEquals(
                "RecordFixture[i=42, s=null, l=100500, f=0.5, d=5.0, arr=null, b=true]",
                Objects.toString(withNulls));
    }

    @Test
    void equalsAndHashCodeMatchJdkObjectMethods() {
        var same = new RecordFixture(42, null, 100500, 0.5f, 5d, null, true);
        assertEquals(same, same);

        var s = "So cool!";
        var arr = new String[]{"Hello", "World!"};
        assertEquals(
                new RecordFixture(42, s, 100500, 0.5f, 5d, arr, true),
                new RecordFixture(42, s, 100500, 0.5f, 5d, arr, true));

        assertNotEquals(
                new RecordFixture(42, "l", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true),
                new RecordFixture(42, "l", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true));

        var a = new RecordFixture(1, "x", 2L, Float.NaN, -0.0d, null, false);
        var b = new RecordFixture(1, "x", 2L, Float.NaN, -0.0d, null, false);
        var c = new RecordFixture(1, "x", 2L, Float.NaN, +0.0d, null, false);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);

        assertEquals(jdkRecordHashCode(RecordFixture.DUMMY), Objects.hashCode(RecordFixture.DUMMY));
        var populated = new RecordFixture(42, "Hi", 100500, 0.5f, 5d, new String[]{"Hello", "World!"}, true);
        assertEquals(jdkRecordHashCode(populated), Objects.hashCode(populated));
    }

    @Test
    void genericsPrimitivesAndCustomOverridesWork() {
        var a = new RecordFixture.AllPrimitives((byte) 1, (short) 2, 'C', 4, 5L, 1.5f, 2.5d, true);
        var b = new RecordFixture.AllPrimitives((byte) 1, (short) 2, 'C', 4, 5L, 1.5f, 2.5d, true);
        assertEquals("1:2:C:4:5:1.5:2.5:true", a.summary());
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());

        assertEquals("abc#9", new RecordFixture.CustomToStringRecord(9, "abc").toString());

        var p = new RecordFixture.Point(3, 4);
        assertEquals(3, p.x());
        assertEquals(4, p.y());
        assertEquals("Earth", RecordFixture.Person.PLANET);
        assertEquals(new RecordFixture.Pair<>("k", 1), new RecordFixture.Pair<>("k", 1));

        var m1 = new RecordFixture.MultipleTypes(true, (byte) 1, (short) 2, 3, 4L, 1.0f, 2.0d, "x", p);
        var m2 = new RecordFixture.MultipleTypes(true, (byte) 1, (short) 2, 3, 4L, 1.0f, 2.0d, "x", p);
        assertNotEquals(m1, m2);
        assertEquals("different string: x", m1.str());
    }

    private static int jdkRecordHashCode(RecordFixture r) {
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
