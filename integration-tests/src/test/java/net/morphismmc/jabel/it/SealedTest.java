package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import org.junit.jupiter.api.Test;

class SealedTest {

    @Test
    void sealedNonSealedAndPrivatePermitsWork() {
        var fixture = new SealedFixture();
        var circle = fixture.new Circle();
        assertEquals("Circle", circle.getName());
        assertEquals("Square", circle.test());

        var special = fixture.new SpecialRectangle();
        assertEquals("Rectangle", special.getName());

        assertInstanceOf(SealedFixture.SealedParent.class, SealedFixture.SealedParent.create());
    }
}
