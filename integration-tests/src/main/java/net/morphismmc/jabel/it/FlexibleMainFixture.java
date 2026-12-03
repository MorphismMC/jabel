package net.morphismmc.jabel.it;

/// `compact-main` integration fixture (Java 25, JEP 512): instance `main()`, static no-arg
/// `main()`, and package-private `main(String[])` entry points bridged to Java 8 `public static
/// void main(String[])`. See also the default-package `CompactMainFixture.java` compact source
/// file.
public class FlexibleMainFixture {

    public static class InstanceMainEntry {
        public static String last = "";

        void main() {
            last = "instance-main";
        }
    }

    public static class StaticNoArgMainEntry {
        public static String last = "";

        static void main() {
            last = "static-no-arg";
        }
    }

    public static class PackagePrivateMainArgsEntry {
        public static String last = "";

        static void main(String[] args) {
            last = "pkg-args:" + args.length;
        }
    }
}
