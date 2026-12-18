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

import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.Tree;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Extracts stable names from parse-only Java syntax trees.
 *
 * <p>The methods avoid pretty-printed tree text and use only identifier tokens exposed by the compiler tree API. The
 * stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JavaNames {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private JavaNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the dotted name represented by an identifier or a pure member-select chain.
     *
     * @param tree syntax tree to inspect
     * @return dotted name, or {@code null} when the tree is not a pure name chain
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String qualifiedName(@NotNull final Tree tree) {
        Objects.requireNonNull(tree, "tree");
        final Deque<String> segments = new ArrayDeque<>();
        Tree current = tree;
        while (current instanceof final MemberSelectTree select) {
            segments.addFirst(select.getIdentifier().toString());
            current = select.getExpression();
        }
        if (!(current instanceof final IdentifierTree identifier)) {
            return null;
        }
        segments.addFirst(identifier.getName().toString());
        return String.join(".", segments);
    }

    /**
     * Infers the package prefix of a source-level qualified name.
     *
     * <p>A trailing wildcard is removed. Leading segments whose first character is lower-case form the package;
     * scanning stops at the first type-like segment. An empty or type-first name has no inferred package.
     *
     * @param qualifiedName dotted source-level name
     * @return inferred package, or the empty string when no package prefix exists
     * @throws NullPointerException if {@code qualifiedName} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String packageOf(@NotNull final String qualifiedName) {
        Objects.requireNonNull(qualifiedName, "qualifiedName");
        final String name = qualifiedName.endsWith(".*")
                ? qualifiedName.substring(0, qualifiedName.length() - 2)
                : qualifiedName;
        if (name.isEmpty()) {
            return "";
        }
        final String[] segments = name.split("\\.", -1);
        final StringBuilder result = new StringBuilder();
        for (final String segment : segments) {
            if (segment.isEmpty() || !Character.isLowerCase(segment.charAt(0))) {
                break;
            }
            if (!result.isEmpty()) {
                result.append('.');
            }
            result.append(segment);
        }
        return result.toString();
    }

    /**
     * Reports whether a package contains an exact {@code internal} segment.
     *
     * @param packageName package to inspect
     * @return {@code true} when one segment is exactly {@code internal}
     * @throws NullPointerException if {@code packageName} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isInternal(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        final String[] segments = packageName.split("\\.", -1);
        for (final String segment : segments) {
            if ("internal".equals(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a dotted name equals a prefix or lies below it.
     *
     * @param name name to test
     * @param prefix package or type prefix
     * @return {@code true} for equality or a segment-boundary prefix match
     * @throws NullPointerException if {@code name} or {@code prefix} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isWithin(@NotNull final String name, @NotNull final String prefix) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(prefix, "prefix");
        return name.equals(prefix) || name.startsWith(prefix + ".");
    }

    /**
     * Returns the segment following the last dot.
     *
     * @param qualifiedName dotted or simple name
     * @return final segment, or the input itself when it has no dot
     * @throws NullPointerException if {@code qualifiedName} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String simpleName(@NotNull final String qualifiedName) {
        Objects.requireNonNull(qualifiedName, "qualifiedName");
        final int separator = qualifiedName.lastIndexOf('.');
        return qualifiedName.substring(separator + 1);
    }
}
