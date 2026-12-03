package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FlexibleConstructorTest {

    @Test
    void prologuesValidationAndDelegationWork() {
        var ok = new FlexibleConstructorFixture.Child(6);
        assertEquals(11, ok.baseValue);
        assertEquals(22, ok.childTag);
        assertTrue(ok.valid);

        var small = new FlexibleConstructorFixture.Child(1);
        assertEquals(6, small.baseValue);
        assertEquals(12, small.childTag);
        assertFalse(small.valid);

        var parsedOk = new FlexibleConstructorFixture.Child("7");
        assertEquals(7, parsedOk.baseValue);
        assertEquals(70, parsedOk.childTag);
        assertTrue(parsedOk.valid);

        var parsedBad = new FlexibleConstructorFixture.Child("nope");
        assertEquals(0, parsedBad.baseValue);
        assertEquals(-1, parsedBad.childTag);
        assertFalse(parsedBad.valid);

        var delegated = new FlexibleConstructorFixture.Child(4, true);
        assertEquals(11, delegated.baseValue);
        assertEquals(22, delegated.childTag);
        assertTrue(delegated.valid);

        var err = assertThrows(IllegalArgumentException.class, () -> new FlexibleConstructorFixture.Child(-1));
        assertEquals("raw must be >= 0", err.getMessage());
    }

    @Test
    void complexProloguesInnerLocalAnonymousAndRecordsWork() {
        var cp = new FlexibleConstructorFixture.ComplexPrologue(10);
        assertEquals(20, cp.baseValue);

        var ml = new FlexibleConstructorFixture.ManyLocals(10, 4);
        assertEquals(14, ml.baseValue);
        assertEquals("10/4", ml.label);
        assertEquals(2.5d, ml.ratio, 0.0d);

        var sp1 = new FlexibleConstructorFixture.SpoofChild(99);
        assertEquals(99, sp1.baseValue);
        assertFalse(sp1.spoofed);

        var sp2 = new FlexibleConstructorFixture.SpoofChild(new Object[]{"a"});
        assertEquals(0, sp2.baseValue);
        assertTrue(sp2.spoofed);

        var sp3 = new FlexibleConstructorFixture.SpoofChild(new Object[]{77}, null);
        assertEquals(77, sp3.baseValue);
        assertTrue(sp3.spoofed);

        var sp4 = new FlexibleConstructorFixture.SpoofChild("55");
        assertEquals(55, sp4.baseValue);

        var owner = new FlexibleConstructorFixture.OuterOwner();
        var inner = owner.new InnerChild(4);
        assertEquals(12, inner.baseValue);
        assertEquals(13, inner.combined);

        var rec = new FlexibleConstructorFixture.FlexibleRecord(" hi ");
        assertEquals(2, rec.x());
        assertEquals(20, rec.y());

        // seed=2 -> next=6, tag=12, baseValue=6, anon=3 -> 21
        assertEquals(21, FlexibleConstructorFixture.runLocalAndAnonymous(2));
    }
}
