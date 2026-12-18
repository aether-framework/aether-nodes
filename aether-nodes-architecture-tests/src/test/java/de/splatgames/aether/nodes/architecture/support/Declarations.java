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

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import javax.lang.model.element.Modifier;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Set;

/**
 * Classifies source declarations without compiler attribution.
 *
 * <p>Visibility includes Java's implicit interface members, enum constants and record components. Local and anonymous
 * classes form an unpublished boundary for every nested declaration. The stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Declarations {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private Declarations() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a class is top-level or directly nested in another class.
     *
     * @param classPath path whose leaf is a class declaration
     * @return {@code true} for top-level and member classes, otherwise {@code false}
     * @throws NullPointerException if {@code classPath} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isMemberOrTopLevel(@NotNull final TreePath classPath) {
        Objects.requireNonNull(classPath, "classPath");
        final TreePath parent = classPath.getParentPath();
        return parent != null
                && (parent.getLeaf() instanceof CompilationUnitTree || parent.getLeaf() instanceof ClassTree);
    }

    /**
     * Reports whether a variable tree is an enum constant of its enclosing enum.
     *
     * @param variable variable declaration
     * @param enclosing enclosing type
     * @return {@code true} for an enum constant
     * @throws NullPointerException if either parameter is {@code null}
     */
    @Contract(pure = true)
    public static boolean isEnumConstant(@NotNull final VariableTree variable,
                                         @NotNull final ClassTree enclosing) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(enclosing, "enclosing");
        if (enclosing.getKind() != Tree.Kind.ENUM
                || !(variable.getInitializer() instanceof final NewClassTree initializer)) {
            return false;
        }
        final String identifier = JavaNames.qualifiedName(initializer.getIdentifier());
        return enclosing.getSimpleName().contentEquals(identifier == null ? "" : JavaNames.simpleName(identifier));
    }

    /**
     * Reports whether a variable tree is a record component.
     *
     * @param variable variable declaration
     * @param enclosing enclosing type
     * @return {@code true} for a non-static variable member of a record
     * @throws NullPointerException if either parameter is {@code null}
     */
    @Contract(pure = true)
    public static boolean isRecordComponent(@NotNull final VariableTree variable,
                                            @NotNull final ClassTree enclosing) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(enclosing, "enclosing");
        return enclosing.getKind() == Tree.Kind.RECORD
                && !variable.getModifiers().getFlags().contains(Modifier.STATIC);
    }

    /**
     * Reports whether a source declaration is visible as public API.
     *
     * @param path path whose leaf is a class, method or variable declaration
     * @return {@code true} when the declaration and all enclosing types are published
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isPublished(@NotNull final TreePath path) {
        Objects.requireNonNull(path, "path");
        final Tree leaf = path.getLeaf();
        if (!(leaf instanceof ClassTree || leaf instanceof MethodTree || leaf instanceof VariableTree)) {
            return false;
        }
        final Deque<TreePath> classPaths = enclosingClasses(path);
        if (classPaths.isEmpty()) {
            return false;
        }
        boolean enclosingPublished = true;
        for (final TreePath classPath : classPaths) {
            final ClassTree type = (ClassTree) classPath.getLeaf();
            final TreePath parentPath = classPath.getParentPath();
            if (parentPath == null) {
                return false;
            }
            final Tree parent = parentPath.getLeaf();
            if (parent instanceof CompilationUnitTree) {
                enclosingPublished = type.getModifiers().getFlags().contains(Modifier.PUBLIC);
            } else if (parent instanceof final ClassTree enclosing) {
                enclosingPublished = enclosingPublished
                        && hasPublishedVisibility(type.getModifiers().getFlags(), enclosing);
            } else {
                return false;
            }
            if (!enclosingPublished) {
                return false;
            }
        }
        if (leaf instanceof ClassTree) {
            return true;
        }
        final ClassTree enclosing = (ClassTree) classPaths.getLast().getLeaf();
        if (leaf instanceof final MethodTree method
                && method.getName().contentEquals("<init>")
                && enclosing.getKind() == Tree.Kind.ENUM) {
            return false;
        }
        if (leaf instanceof final VariableTree variable) {
            if (isEnumConstant(variable, enclosing) || isRecordComponent(variable, enclosing)) {
                return true;
            }
            return hasPublishedVisibility(variable.getModifiers().getFlags(), enclosing);
        }
        final MethodTree method = (MethodTree) leaf;
        return hasPublishedVisibility(method.getModifiers().getFlags(), enclosing);
    }

    /**
     * Returns a stable human-readable declaration description.
     *
     * @param member class member or nested type
     * @param enclosing enclosing type
     * @return declaration kind and source name
     * @throws NullPointerException if either parameter is {@code null}
     * @throws IllegalArgumentException if the tree is not a supported declaration kind
     */
    @NotNull
    public static String describe(@NotNull final Tree member, @NotNull final ClassTree enclosing) {
        Objects.requireNonNull(member, "member");
        Objects.requireNonNull(enclosing, "enclosing");
        if (member instanceof final ClassTree type) {
            return "type " + type.getSimpleName();
        }
        if (member instanceof final VariableTree variable) {
            if (isEnumConstant(variable, enclosing)) {
                return "enum constant " + variable.getName();
            }
            if (isRecordComponent(variable, enclosing)) {
                return "record component " + variable.getName();
            }
            return "field " + variable.getName();
        }
        if (member instanceof final MethodTree method) {
            if (method.getName().contentEquals("<init>")) {
                return "constructor " + enclosing.getSimpleName();
            }
            if (enclosing.getKind() == Tree.Kind.ANNOTATION_TYPE) {
                return "annotation element " + method.getName();
            }
            return "method " + method.getName();
        }
        throw new IllegalArgumentException("unsupported declaration kind: " + member.getKind());
    }

    /**
     * Builds the qualified name of a member or top-level type.
     *
     * @param classPath path whose leaf is a class declaration
     * @param packageName declared package, possibly empty
     * @return package and enclosing simple names joined with dots
     * @throws NullPointerException if either parameter is {@code null}
     */
    @NotNull
    public static String qualifiedTypeName(@NotNull final TreePath classPath,
                                           @NotNull final String packageName) {
        Objects.requireNonNull(classPath, "classPath");
        Objects.requireNonNull(packageName, "packageName");
        final Deque<String> names = new ArrayDeque<>();
        TreePath current = classPath;
        while (current != null) {
            if (current.getLeaf() instanceof final ClassTree type) {
                names.addFirst(type.getSimpleName().toString());
            }
            current = current.getParentPath();
        }
        final String nested = String.join(".", names);
        return packageName.isEmpty() ? nested : packageName + "." + nested;
    }

    /**
     * Returns enclosing class paths from outermost to innermost.
     *
     * @param path declaration path
     * @return ordered class-path deque
     */
    @NotNull
    private static Deque<TreePath> enclosingClasses(@NotNull final TreePath path) {
        final Deque<TreePath> result = new ArrayDeque<>();
        TreePath current = path;
        while (current != null) {
            if (current.getLeaf() instanceof ClassTree) {
                result.addFirst(current);
            }
            current = current.getParentPath();
        }
        return result;
    }

    /**
     * Tests explicit or interface-implied member visibility.
     *
     * @param flags declaration modifiers
     * @param enclosing enclosing type
     * @return {@code true} for public or protected API visibility
     */
    private static boolean hasPublishedVisibility(@NotNull final Set<Modifier> flags,
                                                  @NotNull final ClassTree enclosing) {
        if (flags.contains(Modifier.PUBLIC) || flags.contains(Modifier.PROTECTED)) {
            return true;
        }
        final boolean interfaceLike = enclosing.getKind() == Tree.Kind.INTERFACE
                || enclosing.getKind() == Tree.Kind.ANNOTATION_TYPE;
        return interfaceLike && !flags.contains(Modifier.PRIVATE);
    }
}
