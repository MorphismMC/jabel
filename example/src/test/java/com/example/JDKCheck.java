package com.example;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class JDKCheck {

    @Test(expected = ClassNotFoundException.class)
    public void isJava8() throws Exception {
        assertEquals("1.8", System.getProperty("java.specification.version"));
        Class.forName("java.lang.StackWalker");
    }
}
