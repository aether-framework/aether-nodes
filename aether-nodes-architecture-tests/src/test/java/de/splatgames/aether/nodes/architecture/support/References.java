/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.architecture.support;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Collects import and source-level qualified-name references without attribution.
 *
 * <p>The qualified-name heuristic recognizes a lower-case package prefix followed by a type-like segment and
 * suppresses chains rooted at any declared variable. It favors avoiding false module-boundary findings over resolving
 * every legal expression. The stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class References {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private References() {
        throw new AssertionError("no instances");
    }

    /**
     * Collects imports followed by qualified references in source order.
     *
     * @param source parsed source to inspect
     * @return fresh unmodifiable reference list
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<Reference> collect(@NotNull final ParsedSource source) {
        Objects.requireNonNull(source, "source");
        final CompilationUnitTree unit = source.unit();
        final Set<String> variables = declaredVariables(unit);
        final List<Reference> result = new ArrayList<>();
        for (final ImportTree importTree : unit.getImports()) {
            final String name = JavaNames.qualifiedName(importTree.getQualifiedIdentifier());
            if (name != null) {
                final Origin origin = importTree.isStatic() ? Origin.STATIC_IMPORT : Origin.IMPORT;
                result.add(new Reference(name, JavaNames.packageOf(name), importTree, origin));
            }
        }
        final TreePath root = new TreePath(unit);
        final TreePathScanner<Void, Void> scanner = new TreePathScanner<>() {
            /*
             * Adds outermost package-shaped member-select chains.
             *
             * @param node member-select candidate
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitMemberSelect(@NotNull final MemberSelectTree node, @Nullable final Void unused) {
                final TreePath current = this.getCurrentPath();
                final TreePath parentPath = current.getParentPath();
                final Tree parent = parentPath == null ? null : parentPath.getLeaf();
                if (!(parent instanceof final MemberSelectTree parentSelect)
                        || !Objects.equals(parentSelect.getExpression(), node)) {
                    final String name = JavaNames.qualifiedName(node);
                    if (name != null && isPackageShaped(name, variables)) {
                        final String packageName = JavaNames.packageOf(name);
                        if (!packageName.isEmpty()) {
                            result.add(new Reference(name, packageName, node, Origin.QUALIFIED_NAME));
                        }
                    }
                }
                return super.visitMemberSelect(node, null);
            }
        };
        for (final Tree declaration : unit.getTypeDecls()) {
            scanner.scan(new TreePath(root, declaration), null);
        }
        return List.copyOf(result);
    }

    /**
     * Collects code identifiers while excluding imports, package declarations and JavaDoc.
     *
     * @param source parsed source to inspect
     * @return immutable set of identifier spellings
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static @Unmodifiable Set<String> codeIdentifiers(@NotNull final ParsedSource source) {
        Objects.requireNonNull(source, "source");
        final Set<String> result = new LinkedHashSet<>();
        final CompilationUnitTree unit = source.unit();
        final TreePath root = new TreePath(unit);
        final TreePathScanner<Void, Void> scanner = new TreePathScanner<>() {
            /*
             * Records each identifier token used in code.
             *
             * @param node identifier tree
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitIdentifier(@NotNull final IdentifierTree node, @Nullable final Void unused) {
                result.add(node.getName().toString());
                return super.visitIdentifier(node, null);
            }
        };
        for (final Tree declaration : unit.getTypeDecls()) {
            scanner.scan(new TreePath(root, declaration), null);
        }
        return Set.copyOf(result);
    }

    /**
     * Collects every variable declaration name in a compilation unit.
     *
     * @param unit compilation unit to scan
     * @return immutable declared-name set
     */
    @NotNull
    private static Set<String> declaredVariables(@NotNull final CompilationUnitTree unit) {
        final Set<String> result = new LinkedHashSet<>();
        new TreePathScanner<Void, Void>() {
            /*
             * Records fields, parameters, locals, resources, patterns and record components uniformly.
             *
             * @param node variable declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                result.add(node.getName().toString());
                return super.visitVariable(node, null);
            }
        }.scan(unit, null);
        return Set.copyOf(result);
    }

    /**
     * Tests whether a pure chain has an unshadowed lower-case root and a later type-like segment.
     *
     * @param qualifiedName dotted pure chain
     * @param variables all declared variable names in the unit
     * @return {@code true} when the chain is treated as package-qualified code
     */
    private static boolean isPackageShaped(@NotNull final String qualifiedName,
                                           @NotNull final Set<String> variables) {
        final String[] segments = qualifiedName.split("\\.", -1);
        if (segments.length < 2) {
            return false;
        }
        final String leftmost = segments[0];
        if (leftmost.isEmpty() || leftmost.charAt(0) < 'a' || leftmost.charAt(0) > 'z'
                || "this".equals(leftmost) || "super".equals(leftmost) || variables.contains(leftmost)) {
            return false;
        }
        for (int index = 1; index < segments.length; index++) {
            final String segment = segments[index];
            if (!segment.isEmpty() && segment.charAt(0) >= 'A' && segment.charAt(0) <= 'Z') {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes one import or qualified code reference.
     *
     * @param qualifiedName complete dotted source name
     * @param packageName inferred package prefix
     * @param tree syntax tree used for source location
     * @param origin syntactic origin of the reference
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reference(@NotNull String qualifiedName, @NotNull String packageName, @NotNull Tree tree,
                            @NotNull Origin origin) {

        /**
         * Rejects null reference components.
         *
         * @param qualifiedName complete dotted source name
         * @param packageName inferred package prefix
         * @param tree source syntax tree
         * @param origin syntactic origin
         * @throws NullPointerException if any component is {@code null}
         */
        public Reference {
            Objects.requireNonNull(qualifiedName, "qualifiedName");
            Objects.requireNonNull(packageName, "packageName");
            Objects.requireNonNull(tree, "tree");
            Objects.requireNonNull(origin, "origin");
        }
    }

    /**
     * Identifies the syntax that contributed a collected reference.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Origin {

        /**
         * Non-static import declaration.
         */
        IMPORT,

        /**
         * Static import declaration.
         */
        STATIC_IMPORT,

        /**
         * Qualified name appearing in code.
         */
        QUALIFIED_NAME
    }
}
