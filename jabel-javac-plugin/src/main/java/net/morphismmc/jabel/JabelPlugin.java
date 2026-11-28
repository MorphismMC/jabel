package net.morphismmc.jabel;

import net.morphismmc.jabel.feature.BuiltInFeatures;
import net.morphismmc.jabel.javac.JavacFrontend;
import net.morphismmc.jabel.lowering.BytecodeLoweringPipeline;
import net.morphismmc.jabel.lowering.LanguageFeature;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Plugin;

import java.util.List;

/**
 * Jabel v2 {@code javac} compiler plugin.
 */
public final class JabelPlugin implements Plugin {

    @Override
    public String getName() {
        return "jabel";
    }

    @Override
    public boolean autoStart() {
        return true;
    }

    @Override
    public void init(JavacTask task, String... args) {
        JabelConfig config = JabelConfig.parse(args);
        List<LanguageFeature> features = BuiltInFeatures.all();
        BytecodeLoweringPipeline pipeline = new BytecodeLoweringPipeline(features);
        JavacFrontend.install(task, config, features, pipeline);

        if (config.debug()) {
            System.out.println("Jabel v2 initialized (target=" + config.targetRelease()
                    + ", keepSealedMetadata=" + config.keepSealedMetadata()
                    + ", disabled=" + config.disabledFeatures() + ")");
        }
    }
}
