package net.morphismmc.jabel.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CompactMainTest {

    @Test
    void compactSourceFilesAndFlexibleMainsWork() throws Exception {
        FlexibleMainFixture.InstanceMainEntry.main(new String[0]);
        assertEquals("instance-main", FlexibleMainFixture.InstanceMainEntry.last);

        FlexibleMainFixture.StaticNoArgMainEntry.main(new String[0]);
        assertEquals("static-no-arg", FlexibleMainFixture.StaticNoArgMainEntry.last);

        FlexibleMainFixture.PackagePrivateMainArgsEntry.main(new String[]{"a", "b"});
        assertEquals("pkg-args:2", FlexibleMainFixture.PackagePrivateMainArgsEntry.last);

        var compactClass = Class.forName("CompactMainFixture");
        var bridgeMain = compactClass.getMethod("main", String[].class);
        bridgeMain.setAccessible(true);
        bridgeMain.invoke(null, (Object) new String[0]);

        var resultField = compactClass.getDeclaredField("lastResult");
        resultField.setAccessible(true);
        assertEquals("compact:v25:1", resultField.get(null));
    }
}
