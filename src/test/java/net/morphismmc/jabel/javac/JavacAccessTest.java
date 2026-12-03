package net.morphismmc.jabel.javac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JavacAccessTest {

    @Test
    void fieldAccessWalksSuperclassHierarchyAndMutatesPrivateFields() throws Exception {
        ChildTarget target = new ChildTarget();
        Field inherited = BaseTarget.class.getDeclaredField("secret");
        assertEquals("initial", JavacAccess.get(inherited, target));
        JavacAccess.set(inherited, target, "updated");
        assertEquals("updated", JavacAccess.get(inherited, target));

        MethodHandle getter = JavacAccess.getter(ChildTarget.class, "secret");
        MethodHandle setter = JavacAccess.setter(ChildTarget.class, "secret");
        assertEquals("updated", JavacAccess.invoke(getter, target));
        JavacAccess.invoke(setter, target, "via-handle");
        assertEquals("via-handle", JavacAccess.invoke(getter, target));

        assertThrows(NoSuchFieldException.class, () -> JavacAccess.getter(ChildTarget.class, "doesNotExist"));
        assertThrows(NoSuchFieldException.class, () -> JavacAccess.setter(ChildTarget.class, "doesNotExist"));
    }

    @Test
    void methodWalksSuperclassHierarchy() throws Exception {
        ChildTarget target = new ChildTarget();
        MethodHandle inherited = JavacAccess.method(ChildTarget.class, "combine", String.class, int.class);
        assertEquals("abc:42", JavacAccess.invoke(inherited, target, "abc", 42));

        assertThrows(NoSuchMethodException.class, () -> JavacAccess.method(ChildTarget.class, "missing"));
    }

    @Test
    void getterAndSetterReadAndMutateInheritedPrivateFinalField() throws Exception {
        ChildTarget target = new ChildTarget();
        MethodHandle getter = JavacAccess.getter(ChildTarget.class, "finalSecret");
        MethodHandle setter = JavacAccess.setter(ChildTarget.class, "finalSecret");

        assertEquals("locked", JavacAccess.invoke(getter, target));
        JavacAccess.invoke(setter, target, "unlocked");
        assertEquals("unlocked", JavacAccess.invoke(getter, target));
    }

    @Test
    void varargsMethodAndConstructorPreserveArrayArgumentWithoutDoubleWrapping() throws Exception {
        MethodHandle join = JavacAccess.method(VarargsTarget.class, "join", String.class, Object[].class);
        assertEquals("tag:a,b", JavacAccess.invoke(join, "tag", new Object[] {"a", "b"}));

        MethodHandle ctor = JavacAccess.constructor(VarargsTarget.class, String.class, Object[].class);
        VarargsTarget created = (VarargsTarget) JavacAccess.invoke(ctor, "ctor", new Object[] {1, 2});
        assertNotNull(created);
        assertEquals("ctor:1,2", created.formatted);
    }

    @Test
    void jdkCompilerRemainsClosedWhenAccessingInternals() throws Exception {
        Module jdkCompiler = ModuleLayer.boot().findModule("jdk.compiler").orElseThrow();
        ClassLoader compilerLoader = ClassLoader.getPlatformClassLoader();
        Class<?> featureCls = Class.forName("com.sun.tools.javac.code.Source$Feature", true, compilerLoader);
        MethodHandle minLevelGetter = JavacAccess.getter(featureCls, "minLevel");
        MethodHandle minLevelSetter = JavacAccess.setter(featureCls, "minLevel");
        Enum<?> records = JavacAccess.enumMap(featureCls).get("RECORDS");
        assertNotNull(records);
        Object original = JavacAccess.invoke(minLevelGetter, records);
        assertNotNull(original);
        JavacAccess.invoke(minLevelSetter, records, original);

        Class<?> contextCls = Class.forName("com.sun.tools.javac.util.Context", true, compilerLoader);
        assertNotNull(JavacAccess.method(contextCls, "key", Class.class));

        assertFalse(jdkCompiler.isOpen("com.sun.tools.javac.code"));
        assertFalse(jdkCompiler.isOpen("com.sun.tools.javac.util"));
    }

    @Test
    void enumMapReturnsAllConstantsUnmodifiable() {
        Map<String, Enum<?>> map = JavacAccess.enumMap(SampleEnum.class);
        assertEquals(Map.of("ALPHA", SampleEnum.ALPHA, "BETA", SampleEnum.BETA), map);
        assertThrows(UnsupportedOperationException.class, () -> map.put("GAMMA", SampleEnum.ALPHA));

        assertThrows(IllegalStateException.class, () -> JavacAccess.enumMap(String.class));
    }

    @Test
    void invokeUnwrapsUncheckedCausesAndWrapsCheckedCauses() throws Exception {
        MethodHandle throwRuntime = JavacAccess.method(ThrowingTarget.class, "throwRuntime");
        IllegalArgumentException iae =
                assertThrows(IllegalArgumentException.class, () -> JavacAccess.invoke(throwRuntime));
        assertEquals("bad arg", iae.getMessage());

        MethodHandle throwError = JavacAccess.method(ThrowingTarget.class, "throwError");
        AssertionError ae = assertThrows(AssertionError.class, () -> JavacAccess.invoke(throwError));
        assertEquals("boom", ae.getMessage());

        MethodHandle throwChecked = JavacAccess.method(ThrowingTarget.class, "throwChecked");
        IllegalStateException wrappedMethod =
                assertThrows(IllegalStateException.class, () -> JavacAccess.invoke(throwChecked));
        assertNotNull(wrappedMethod.getCause());
        assertEquals(IOException.class, wrappedMethod.getCause().getClass());

        MethodHandle ctorRuntime = JavacAccess.constructor(ThrowingTarget.class, int.class);
        IllegalArgumentException ctorIae =
                assertThrows(IllegalArgumentException.class, () -> JavacAccess.invoke(ctorRuntime, 1));
        assertEquals("ctor runtime", ctorIae.getMessage());

        MethodHandle ctorChecked = JavacAccess.constructor(ThrowingTarget.class, String.class);
        IllegalStateException wrappedCtor =
                assertThrows(IllegalStateException.class, () -> JavacAccess.invoke(ctorChecked, "x"));
        assertSame(IOException.class, wrappedCtor.getCause().getClass());
    }

    private enum SampleEnum {
        ALPHA,
        BETA
    }

    private static class BaseTarget {
        @SuppressWarnings("unused")
        private String secret = "initial";

        @SuppressWarnings("unused")
        private final String finalSecret = "locked";

        @SuppressWarnings("unused")
        private String combine(String prefix, int count) {
            return prefix + ":" + count;
        }
    }

    private static final class ChildTarget extends BaseTarget {}

    private static final class VarargsTarget {
        final String formatted;

        @SuppressWarnings("unused")
        private VarargsTarget(String prefix, Object... args) {
            this.formatted = join(prefix, args);
        }

        private static String join(String prefix, Object... args) {
            StringBuilder sb = new StringBuilder(prefix).append(':');
            for (int i = 0; i < args.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(args[i]);
            }
            return sb.toString();
        }
    }

    private static final class ThrowingTarget {
        @SuppressWarnings("unused")
        private ThrowingTarget(int x) {
            throw new IllegalArgumentException("ctor runtime");
        }

        @SuppressWarnings("unused")
        private ThrowingTarget(String s) throws IOException {
            throw new IOException("ctor checked");
        }

        @SuppressWarnings("unused")
        private static void throwRuntime() {
            throw new IllegalArgumentException("bad arg");
        }

        @SuppressWarnings("unused")
        private static void throwError() {
            throw new AssertionError("boom");
        }

        @SuppressWarnings("unused")
        private static void throwChecked() throws IOException {
            throw new IOException("checked");
        }
    }
}
