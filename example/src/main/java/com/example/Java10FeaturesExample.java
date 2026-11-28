package com.example;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Java 10 syntax examples lowered to Java 8: local variable type inference ({@code var}).
 */
public class Java10FeaturesExample {

    public String varExamples() {
        var str = "hello";
        var num = 42;
        var list = new ArrayList<String>();
        var map = new HashMap<String, Integer>();

        list.add(str);
        map.put("key", num);

        for (var i = 0; i < 3; i++) {
            list.add("item" + i);
        }
        var totalLen = 0;
        for (var item : list) {
            totalLen += item.length();
        }
        return list.size() + ":" + map.get("key") + ":" + totalLen;
    }
}
