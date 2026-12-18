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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Chooses deterministic Java type references and the single-type imports they require.
 *
 * <h2>Usage</h2>
 * A table is created for one generated compilation unit. Names declared by that unit and same-package names that could
 * clash are reserved before the first reference. The first referenced type for an available simple name binds that
 * spelling; later types with the same simple name are qualified.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=javaImports :
 * final JavaImports imports = JavaImports.forPackage("com.example.generated");
 * imports.reserve("Packet");
 * final String list = imports.reference(ClassDesc.of("java.util.List"));
 * final String awtList = imports.reference(ClassDesc.of("java.awt.List"));
 * final String entry = imports.reference(ClassDesc.of("java.util.Map"), List.of("Entry"));
 * final String packet = imports.reference(ClassDesc.of("com.example.api.Packet"));
 * final String text = imports.reference(ClassDesc.of("java.lang.String"));
 * return String.join("\n", imports.declarations()) + "\n"
 *         + String.join(" ", list, awtList, entry, packet, text);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Binary names are interpreted literally as top-level names; a dollar sign is not treated as a nesting separator.
 * Nested types use {@link #reference(ClassDesc, List)} so only the top-level type is imported. A type from the unnamed
 * package cannot be referenced from a named package. An unnamed-package type also cannot use a reserved simple name,
 * because no qualified fallback exists. Same-package and {@code java.lang} types need no declaration; subpackages such
 * as {@code java.lang.invoke} do. A same-package type requested after an earlier simple
 * {@code java.lang} reference with the same name fails instead of changing that reference's meaning.
 *
 * <p>A source variable or field named like the first segment of a qualified fallback, for example {@code java}, can
 * obscure that fallback under Java name-resolution rules. Generated code avoids declaring such segment names.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable and confined to one thread. Returned declaration lists are immutable snapshots. Reference
 * lookup is expected linear time in the name length; declaration export sorts {@code k} imports in
 * {@code O(k log k)} comparisons.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JavaNames
 */
public final class JavaImports {

    /**
     * Package containing the generated compilation unit; empty denotes the unnamed package.
     */
    @NotNull
    private final String packageName;

    /**
     * First canonical type bound to each available simple spelling.
     */
    @NotNull
    private final Map<String, String> bound;

    /**
     * Simple names unavailable for type references.
     */
    @NotNull
    private final Set<String> reserved;

    /**
     * Canonical names that need sorted single-type import declarations.
     */
    @NotNull
    private final Set<String> imports;

    /**
     * Creates an empty import table for one already validated package.
     *
     * @param packageName the package name, or empty for the unnamed package
     */
    private JavaImports(@NotNull final String packageName) {
        this.packageName = packageName;
        this.bound = new HashMap<>();
        this.reserved = new HashSet<>();
        this.imports = new TreeSet<>();
    }

    /**
     * Creates an empty import table for a generated compilation unit.
     *
     * @param packageName the valid Java package name, or an empty string for the unnamed package
     * @return a fresh mutable table confined to the calling thread
     * @throws NullPointerException if {@code packageName} is {@code null}
     * @throws IllegalArgumentException if a non-empty package name contains an invalid segment
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JavaImports forPackage(@NotNull final String packageName) {
        Objects.requireNonNull(packageName, "packageName");
        if (!packageName.isEmpty()) {
            JavaNames.requireQualifiedName(packageName);
        }
        return new JavaImports(packageName);
    }

    /**
     * Returns a usable source reference for a primitive, array or top-level class descriptor.
     *
     * <p>Array ranks are unwrapped iteratively and the element reference follows the same binding rules. A dollar sign
     * in a class display name remains literal and does not imply nesting.
     *
     * @param type the nominal or primitive type descriptor to reference
     * @return a simple, qualified or array source spelling
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if a class package or simple name is invalid, an unnamed-package class is
     *         requested from a named package, or its simple name is reserved without a qualified fallback
     * @throws IllegalStateException if a same-package type would change an earlier simple {@code java.lang} reference
     */
    @NotNull
    public String reference(@NotNull final ClassDesc type) {
        Objects.requireNonNull(type, "type");
        if (type.isPrimitive()) {
            return type.displayName();
        }
        if (type.isArray()) {
            int rank = 0;
            ClassDesc element = type;
            while (element.isArray()) {
                element = element.componentType();
                rank++;
            }
            final String elementReference = reference(element);
            final StringBuilder result = new StringBuilder(elementReference.length() + rank * 2);
            result.append(elementReference);
            for (int dimension = 0; dimension < rank; dimension++) {
                result.append("[]");
            }
            return result.toString();
        }
        if (!type.isClassOrInterface()) {
            throw new IllegalArgumentException("type is not a class, primitive or array descriptor: " + type);
        }

        final String targetPackage = type.packageName();
        final String simpleName = type.displayName();
        if (!JavaNames.isValidIdentifier(simpleName)) {
            throw new IllegalArgumentException("class simple name is not a valid Java identifier: "
                    + JavaLiterals.string(simpleName));
        }
        if (!targetPackage.isEmpty()) {
            JavaNames.requireQualifiedName(targetPackage);
        }
        if (targetPackage.isEmpty() && !this.packageName.isEmpty()) {
            throw new IllegalArgumentException("type " + simpleName
                    + " is in the unnamed package and cannot be referenced from package " + this.packageName);
        }
        if (targetPackage.isEmpty() && this.reserved.contains(simpleName)) {
            throw new IllegalArgumentException("type " + simpleName
                    + " is in the unnamed package and conflicts with reserved name " + simpleName);
        }

        final String canonicalName = targetPackage.isEmpty() ? simpleName : targetPackage + '.' + simpleName;
        if (this.reserved.contains(simpleName)) {
            return canonicalName;
        }
        final String existing = this.bound.get(simpleName);
        if (canonicalName.equals(existing)) {
            return simpleName;
        }
        if (existing != null) {
            if (existing.equals("java.lang." + simpleName) && targetPackage.equals(this.packageName)) {
                throw new IllegalStateException(simpleName + " already refers to " + existing
                        + "; a same-package type would change an earlier reference");
            }
            return canonicalName;
        }

        this.bound.put(simpleName, canonicalName);
        if (!targetPackage.equals(this.packageName) && !targetPackage.equals("java.lang") && !targetPackage.isEmpty()) {
            this.imports.add(canonicalName);
        }
        return simpleName;
    }

    /**
     * Returns a source reference to a top-level class followed by an explicit nested-member path.
     *
     * <p>Only {@code topLevel} participates in import selection. An empty path is equivalent to
     * {@link #reference(ClassDesc)}.
     *
     * @param topLevel the non-array, non-primitive top-level class descriptor
     * @param memberPath the ordered valid Java names below the top-level class
     * @return the selected top-level reference followed by dot-separated member names
     * @throws NullPointerException if {@code topLevel}, {@code memberPath} or an element is {@code null}
     * @throws IllegalArgumentException if {@code topLevel} is not a class descriptor or a member name is invalid
     */
    @NotNull
    public String reference(@NotNull final ClassDesc topLevel, @NotNull final List<String> memberPath) {
        Objects.requireNonNull(topLevel, "topLevel");
        Objects.requireNonNull(memberPath, "memberPath");
        if (!topLevel.isClassOrInterface() || topLevel.isArray() || topLevel.isPrimitive()) {
            throw new IllegalArgumentException("topLevel must be a non-array class descriptor: " + topLevel);
        }
        long suffixLength = 0;
        for (int index = 0; index < memberPath.size(); index++) {
            final String member = Objects.requireNonNull(memberPath.get(index), "memberPath[" + index + "]");
            if (!JavaNames.isValidIdentifier(member)) {
                throw new IllegalArgumentException("memberPath[" + index + "] is not a valid Java identifier: "
                        + JavaLiterals.string(member));
            }
            suffixLength += member.length() + 1L;
        }
        final String base = reference(topLevel);
        final int capacity = TextEscapes.checkedLength(base.length() + suffixLength, "Java type reference");
        final StringBuilder result = new StringBuilder(capacity).append(base);
        for (final String member : memberPath) {
            result.append('.').append(member);
        }
        return result.toString();
    }

    /**
     * Reserves a simple name before references are handed to generated code.
     *
     * <p>Repeated reservation is a no-op. Reserving a name after it has been bound would invalidate an earlier returned
     * reference and therefore fails.
     *
     * @param simpleName the valid Java identifier to keep unavailable
     * @throws NullPointerException if {@code simpleName} is {@code null}
     * @throws IllegalArgumentException if {@code simpleName} is not a valid Java identifier
     * @throws IllegalStateException if a type reference has already bound {@code simpleName}
     */
    public void reserve(@NotNull final String simpleName) {
        Objects.requireNonNull(simpleName, "simpleName");
        if (!JavaNames.isValidIdentifier(simpleName)) {
            throw new IllegalArgumentException("reserved name is not a valid Java identifier: "
                    + JavaLiterals.string(simpleName));
        }
        final String existing = this.bound.get(simpleName);
        if (existing != null) {
            throw new IllegalStateException(simpleName + " already refers to " + existing
                    + "; reserve names before the first reference");
        }
        this.reserved.add(simpleName);
    }

    /**
     * Returns sorted single-type import declarations selected so far.
     *
     * @return an immutable snapshot sorted by canonical name
     */
    @NotNull
    public @Unmodifiable List<String> declarations() {
        final List<String> result = new ArrayList<>(this.imports.size());
        for (final String canonicalName : this.imports) {
            result.add("import " + canonicalName + ';');
        }
        return List.copyOf(result);
    }

    /**
     * Returns a bounded state summary without exposing referenced names.
     *
     * @return the package plus current import and reservation counts
     */
    @NotNull
    @Override
    public String toString() {
        return "JavaImports[package=" + this.packageName + ", imports=" + this.imports.size()
                + ", reserved=" + this.reserved.size() + ']';
    }
}
