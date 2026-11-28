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

import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.tools.Diagnostic;
import java.util.HashSet;
import java.util.Set;

/**
 * Prevents user source code from explicitly referencing Phantom Symbols (e.g. {@code java.lang.Record},
 * {@code SwitchBootstraps}, {@code MatchException}) that are temporarily exposed to javac internals
 * under {@code --release 8}.
 */
final class PhantomSymbolGuard extends TreePathScanner<Void, Void> {

    private final Trees trees;
    private final Elements elements;
    private final CompilationUnitTree compilationUnit;
    private final Set<String> phantomBinaryNames;
    private final Set<String> phantomCanonicalPrefixes;
    private boolean insideImport;

    PhantomSymbolGuard(
            Trees trees,
            Elements elements,
            CompilationUnitTree compilationUnit,
            Set<String> phantomBinaryNames
    ) {
        this.trees = trees;
        this.elements = elements;
        this.compilationUnit = compilationUnit;
        this.phantomBinaryNames = phantomBinaryNames;
        this.phantomCanonicalPrefixes = new HashSet<>();
        for (String binary : phantomBinaryNames) {
            phantomCanonicalPrefixes.add(binary);
            phantomCanonicalPrefixes.add(binary.replace('$', '.'));
        }
    }

    @Override
    public Void visitImport(ImportTree node, Void unused) {
        String target = node.getQualifiedIdentifier().toString();
        for (String prefix : phantomCanonicalPrefixes) {
            if (target.equals(prefix) || target.startsWith(prefix + ".")) {
                reportPhantomUsage(node, prefix);
                return null;
            }
        }
        insideImport = true;
        try {
            return super.visitImport(node, unused);
        } finally {
            insideImport = false;
        }
    }

    @Override
    public Void visitClass(ClassTree node, Void unused) {
        scan(node.getModifiers(), unused);
        scan(node.getTypeParameters(), unused);
        if (node.getKind() != Tree.Kind.RECORD) {
            scan(node.getExtendsClause(), unused);
        }
        scan(node.getImplementsClause(), unused);
        scan(node.getPermitsClause(), unused);
        scan(node.getMembers(), unused);
        return null;
    }

    @Override
    public Void visitIdentifier(IdentifierTree node, Void unused) {
        if (!insideImport) {
            checkCurrentNode(node);
        }
        return super.visitIdentifier(node, unused);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree node, Void unused) {
        if (!insideImport) {
            checkCurrentNode(node);
        }
        return super.visitMemberSelect(node, unused);
    }

    private void checkCurrentNode(Tree node) {
        TreePath path = getCurrentPath();
        Element element = trees.getElement(path);
        if (element == null) {
            return;
        }
        if (element instanceof TypeElement typeElement) {
            String binaryName = elements.getBinaryName(typeElement).toString();
            if (phantomBinaryNames.contains(binaryName)) {
                reportPhantomUsage(node, binaryName);
            }
            return;
        }
        if (element.getKind() == ElementKind.METHOD || element.getKind() == ElementKind.FIELD) {
            Element enclosing = element.getEnclosingElement();
            if (enclosing instanceof TypeElement owner) {
                String ownerBinary = elements.getBinaryName(owner).toString();
                if (!"java.lang.Record".equals(ownerBinary) && phantomBinaryNames.contains(ownerBinary)) {
                    reportPhantomUsage(node, ownerBinary);
                }
            }
        }
    }

    private void reportPhantomUsage(Tree node, String binaryName) {
        trees.printMessage(
                Diagnostic.Kind.ERROR,
                "Cannot directly reference '" + binaryName + "' when targeting Java 8 with Jabel",
                node,
                compilationUnit
        );
    }
}
