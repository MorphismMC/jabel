package com.example;

/**
 * Java 15 syntax examples lowered to Java 8: text blocks, {@code \s}, and line continuations.
 */
public class Java15FeaturesExample {

    public final String basic = """
            Hello
            World
            """;

    public final String json = """
            {"name": "test", "value": 42}
            """;

    public final String withTrailingSpace = """
            Line with space \s
            Next line
            """;

    public final String lineContinuation = """
            Single \
            line""";

    public final String formatted = String.format("""
            Name: %s
            Age: %d
            """, "Alice", 25);
}
