package net.morphismmc.jabel.javac;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TaskEvent;
import com.sun.source.util.TaskListener;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates per-compilation lifecycle:
 * <ul>
 *   <li>Runs {@link PhantomSymbolGuard} after {@code ANALYZE}</li>
 *   <li>Records class hierarchy &amp; sealed permitted subclass metadata into {@link LoweringContext}</li>
 *   <li>Releases {@link SourceFeatures.Lease} when {@code COMPILATION} finishes</li>
 * </ul>
 */
final class CompilationTaskListener implements TaskListener {

    private final Trees trees;
    private final Elements elements;
    private final Set<String> phantomBinaryNames;
    private final Set<String> phantomOnlyPackages;
    private final LoweringContext loweringContext;
    private final SourceFeatures.Lease featureLease;

    CompilationTaskListener(
            JavacTask task,
            Set<String> phantomBinaryNames,
            Set<String> phantomOnlyPackages,
            LoweringContext loweringContext,
            SourceFeatures.Lease featureLease) {
        this.trees = Trees.instance(task);
        this.elements = task.getElements();
        this.phantomBinaryNames = phantomBinaryNames;
        this.phantomOnlyPackages = phantomOnlyPackages;
        this.loweringContext = loweringContext;
        this.featureLease = featureLease;
    }

    @Override
    public void finished(TaskEvent e) {
        switch (e.getKind()) {
            case ANALYZE -> {
                CompilationUnitTree cu = e.getCompilationUnit();
                if (cu != null) {
                    if (!phantomBinaryNames.isEmpty()) {
                        new PhantomSymbolGuard(trees, elements, cu, phantomBinaryNames, phantomOnlyPackages)
                                .scan(cu, null);
                    }
                    collectTypeMetadata(cu);
                }
            }
            case COMPILATION -> featureLease.close();
            default -> {}
        }
    }

    private void collectTypeMetadata(CompilationUnitTree cu) {
        boolean collectSealed = loweringContext.config().keepSealedMetadata();
        new TreePathScanner<Void, @Nullable Void>() {
            @Override
            public Void visitClass(com.sun.source.tree.ClassTree node, @Nullable Void unused) {
                Element el = trees.getElement(getCurrentPath());
                if (el instanceof TypeElement te) {
                    String internalName = elements.getBinaryName(te).toString().replace('.', '/');
                    TypeMirror superMirror = te.getSuperclass();
                    if (superMirror instanceof DeclaredType dt && dt.asElement() instanceof TypeElement superTe) {
                        String superInternal =
                                elements.getBinaryName(superTe).toString().replace('.', '/');
                        loweringContext.recordKnownClass(internalName, superInternal);
                    }
                    if (collectSealed) {
                        List<? extends TypeMirror> permitted = te.getPermittedSubclasses();
                        if (!permitted.isEmpty()) {
                            List<String> permittedNames = new ArrayList<>(permitted.size());
                            for (TypeMirror pm : permitted) {
                                if (pm instanceof DeclaredType pdt && pdt.asElement() instanceof TypeElement pte) {
                                    permittedNames.add(elements.getBinaryName(pte)
                                            .toString()
                                            .replace('.', '/'));
                                }
                            }
                            loweringContext.recordSealedPermittedSubclasses(internalName, permittedNames);
                        }
                    }
                }
                return super.visitClass(node, null);
            }
        }.scan(cu, null);
    }
}
