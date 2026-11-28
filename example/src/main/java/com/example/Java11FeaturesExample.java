package com.example;

import java.util.function.BiFunction;

/**
 * Java 11 syntax examples lowered to Java 8: {@code var} in implicit lambda parameters.
 */
public class Java11FeaturesExample {

    public final BiFunction<String, String, String> concat = (var a, var b) -> a + b;

    public final BiFunction<Integer, Integer, Integer> add = (var x, var y) -> x + y;
}
