package net.morphismmc.jabel.javac;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.tools.Diagnostic;
import net.morphismmc.jabel.lowering.LoweringContext;
import org.jspecify.annotations.Nullable;

/**
 * Prevents user source code from explicitly referencing Phantom Symbols (e.g. {@code java.lang.Record},
 * {@code SwitchBootstraps}, {@code MatchException}) that are temporarily exposed to javac internals
 * under {@code --release 8}.
 */
final class PhantomSymbolGuard extends TreePathScanner<Void, @Nullable Void> {

    private final Trees trees;
    private final Elements elements;
    private final CompilationUnitTree compilationUnit;
    private final Set<String> phantomBinaryNames;
    private final Set<String> phantomCanonicalPrefixes;
    private final Set<String> phantomOnlyPackages;
    private final LoweringContext loweringContext;
    private final boolean collectSealed;
    private @Nullable CharSequence sourceText;
    private boolean insideImport;

    PhantomSymbolGuard(
            Trees trees,
            Elements elements,
            CompilationUnitTree compilationUnit,
            Set<String> phantomBinaryNames,
            Set<String> phantomCanonicalPrefixes,
            Set<String> phantomOnlyPackages,
            LoweringContext loweringContext) {
        this.trees = trees;
        this.elements = elements;
        this.compilationUnit = compilationUnit;
        this.phantomBinaryNames = phantomBinaryNames;
        this.phantomCanonicalPrefixes = phantomCanonicalPrefixes;
        this.phantomOnlyPackages = phantomOnlyPackages;
        this.loweringContext = loweringContext;
        this.collectSealed = loweringContext.config().keepSealedMetadata();
    }

    @Override
    public Void visitImport(ImportTree node, @Nullable Void unused) {
        if (phantomBinaryNames.isEmpty()) {
            return null;
        }
        String target = node.getQualifiedIdentifier().toString();
        for (String prefix : phantomCanonicalPrefixes) {
            if (target.equals(prefix) || target.startsWith(prefix + ".")) {
                reportPhantomUsage(node, prefix);
                return null;
            }
        }
        // Wildcard imports (e.g. `import java.lang.runtime.*;`) only compile because phantom
        // class injection makes the package appear non-empty. Flag them when the package exists
        // solely because of phantoms — stock javac under --release 8 rejects them as missing.
        if (!node.isStatic() && target.endsWith(".*")) {
            String pkg = target.substring(0, target.length() - 2);
            if (phantomOnlyPackages.contains(pkg)) {
                reportPhantomUsage(node, pkg);
                return null;
            }
        }
        insideImport = true;
        try {
            return super.visitImport(node, null);
        } finally {
            insideImport = false;
        }
    }

    @Override
    public Void visitClass(ClassTree node, @Nullable Void unused) {
        recordClassMetadata();
        scan(node.getModifiers(), null);
        scan(node.getTypeParameters(), null);
        if (node.getKind() != Tree.Kind.RECORD) {
            scan(node.getExtendsClause(), null);
        }
        scan(node.getImplementsClause(), null);
        scan(node.getPermitsClause(), null);
        scan(node.getMembers(), null);
        return null;
    }

    @Override
    public Void visitIdentifier(IdentifierTree node, @Nullable Void unused) {
        if (!insideImport && !phantomBinaryNames.isEmpty()) {
            checkCurrentNode(node);
        }
        return super.visitIdentifier(node, null);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree node, @Nullable Void unused) {
        if (!insideImport && !phantomBinaryNames.isEmpty()) {
            checkCurrentNode(node);
        }
        return super.visitMemberSelect(node, null);
    }

    private void recordClassMetadata() {
        Element el = trees.getElement(getCurrentPath());
        if (!(el instanceof TypeElement te)) {
            return;
        }
        String internalName = elements.getBinaryName(te).toString().replace('.', '/');
        TypeMirror superMirror = te.getSuperclass();
        if (superMirror instanceof DeclaredType dt && dt.asElement() instanceof TypeElement superTe) {
            String superInternal = elements.getBinaryName(superTe).toString().replace('.', '/');
            loweringContext.recordKnownClass(internalName, superInternal);
        }
        if (collectSealed) {
            List<? extends TypeMirror> permitted = te.getPermittedSubclasses();
            if (!permitted.isEmpty()) {
                List<String> permittedNames = new ArrayList<>(permitted.size());
                for (TypeMirror pm : permitted) {
                    if (pm instanceof DeclaredType pdt && pdt.asElement() instanceof TypeElement pte) {
                        permittedNames.add(
                                elements.getBinaryName(pte).toString().replace('.', '/'));
                    }
                }
                loweringContext.recordSealedPermittedSubclasses(internalName, permittedNames);
            }
        }
    }

    private void checkCurrentNode(Tree node) {
        TreePath path = getCurrentPath();
        Element element = trees.getElement(path);
        if (element == null) {
            return;
        }
        if (element instanceof TypeElement typeElement) {
            String binaryName = elements.getBinaryName(typeElement).toString();
            if (phantomBinaryNames.contains(binaryName) && !isCompilerGenerated(node)) {
                reportPhantomUsage(node, binaryName);
            }
            return;
        }
        if (element.getKind() == ElementKind.METHOD || element.getKind() == ElementKind.FIELD) {
            Element enclosing = element.getEnclosingElement();
            if (enclosing instanceof TypeElement owner) {
                String ownerBinary = elements.getBinaryName(owner).toString();
                // java.lang.Record declares equals/hashCode/toString overrides that every record call site resolves to
                if (!"java.lang.Record".equals(ownerBinary)
                        && phantomBinaryNames.contains(ownerBinary)
                        && !isCompilerGenerated(node)) {
                    reportPhantomUsage(node, ownerBinary);
                }
            }
        }
    }

    /**
     * javac rewrites {@code var} declarations and implicit lambda parameter types to synthetic
     * type trees carrying the inferred type (e.g. {@code java.lang.Record} when the LUB of two
     * records is inferred). Such nodes do not represent user-written references: synthesized
     * trees have no end position, or their source span does not spell the resolved type name.
     */
    private boolean isCompilerGenerated(Tree node) {
        long start = trees.getSourcePositions().getStartPosition(compilationUnit, node);
        long end = trees.getSourcePositions().getEndPosition(compilationUnit, node);
        if (start < 0 || end < start) {
            return true;
        }
        CharSequence text = sourceText();
        if (text == null || end > text.length()) {
            return false;
        }
        String slice = text.subSequence((int) start, (int) end).toString();
        return !slice.replaceAll("\\s+", "").equals(node.toString().replaceAll("\\s+", ""));
    }

    private @Nullable CharSequence sourceText() {
        if (sourceText == null) {
            try {
                sourceText = compilationUnit.getSourceFile().getCharContent(true);
            } catch (IOException e) {
                sourceText = "";
            }
        }
        return sourceText.isEmpty() ? null : sourceText;
    }

    private void reportPhantomUsage(Tree node, String binaryName) {
        loweringContext
                .logger()
                .debug(
                        "Blocked direct phantom symbol reference '{}' in {}",
                        binaryName,
                        compilationUnit.getSourceFile().getName());
        trees.printMessage(
                Diagnostic.Kind.ERROR,
                "Cannot directly reference '" + binaryName + "' when targeting Java 8 with Jabel",
                node,
                compilationUnit);
    }
}
