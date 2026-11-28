package com.example;

public record RecordExample(int i, String s, long l, float f, double d, String[] arr, boolean b) {

    public static final RecordExample DUMMY = new RecordExample(0, null, 0, 0, 0, null, true);

    public RecordExample {
        if (i > 1_000_000) {
            throw new IllegalArgumentException("'i' is too big");
        }
    }
}
