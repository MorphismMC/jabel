package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PrivateInterfaceMethodTest {

    @Test
    void privateInterfaceMethodsAndSubInterfaceIsolationWork() {
        var impl = new PrivateInterfaceMethodFixture.WithPrivateMethods() {};
        assertEquals(45, impl.compute(5));
        assertEquals(28, impl.computeWithMethodRefs(5));
        assertEquals(21, PrivateInterfaceMethodFixture.WithPrivateMethods.computeStatic(7));
        assertEquals("long:hello", impl.patternSwitchInInterface("hello"));
        assertEquals("short:hi", impl.patternSwitchInInterface("hi"));
        assertEquals("other", impl.patternSwitchInInterface(null));

        var sub = new PrivateInterfaceMethodFixture.SubPrivateInterface() {};
        // SubPrivateInterface.secretOffset() (500) + parent compute(5) (45) = 545 (must not collide)
        assertEquals(545, sub.subCompute(5));
    }
}
