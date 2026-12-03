public static String lastResult = "";

int variable = 1;

void main() {
    var list = new ArrayList<String>(); // java.util implicitly imported from java.base
    list.add("compact");
    list.add(helperMethod());
    lastResult = String.join(":", list) + ":" + new Test().value;
}

private String helperMethod() {
    return "v25";
}

interface TestInterface {
}

class Test implements TestInterface {
    final String value;

    Test() {
        this.value = Integer.toString(variable);
    }
}
