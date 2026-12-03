package net.morphismmc.jabel;

import com.sun.source.util.JavacTask;
import com.sun.source.util.Plugin;
import net.morphismmc.jabel.config.JabelConfig;
import net.morphismmc.jabel.feature.BuiltInFeatures;
import net.morphismmc.jabel.javac.JavacFrontend;
import net.morphismmc.jabel.lowering.LoweringPipeline;

/**
 * Jabel {@code javac} compiler plugin.
 */
public final class JabelPlugin implements Plugin {

    private static final LoweringPipeline PIPELINE = new LoweringPipeline(BuiltInFeatures.lowerers());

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
        JavacFrontend.install(task, config, BuiltInFeatures.featureNames(), BuiltInFeatures.phantomSymbols(), PIPELINE);
    }
}
