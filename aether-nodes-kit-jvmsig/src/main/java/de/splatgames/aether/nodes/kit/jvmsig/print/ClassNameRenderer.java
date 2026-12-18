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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JavaLangTable;
import org.jetbrains.annotations.NotNull;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Selects the first safe source spelling of one flat binary class name.
 *
 * <p>Import lists are retained in declaration order. Hash sets are used only for membership checks and never determine
 * output order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ClassNameRenderer {

    /**
     * Rendering options for the current public call.
     */
    @NotNull
    private final SignaturePrintOptions options;

    /**
     * Type-variable and declaration names that cannot safely be used as class heads.
     */
    @NotNull
    private final Set<String> shadows;

    /**
     * Simple names claimed by single imports.
     */
    @NotNull
    private final Set<String> singleImportNames;

    /**
     * Precomputes membership sets for one printer call.
     *
     * @param options immutable rendering options
     * @param shadows names that shadow class heads
     * @throws NullPointerException if {@code options} or {@code shadows} is {@code null}
     */
    ClassNameRenderer(@NotNull final SignaturePrintOptions options,
            @NotNull final Set<String> shadows) {
        this.options = Objects.requireNonNull(options, "options");
        this.shadows = Set.copyOf(Objects.requireNonNull(shadows, "shadows"));
        final Set<String> names = new HashSet<>();
        for (final String imported : options.imports().singleTypeImports()) {
            names.add(simpleName(imported));
        }
        this.singleImportNames = Set.copyOf(names);
    }

    /**
     * Renders a class descriptor according to separator, import, and shadowing rules.
     *
     * @param descriptor class or interface descriptor
     * @return deterministic Java-like class name
     * @throws NullPointerException if {@code descriptor} is {@code null}
     */
    @NotNull
    String render(@NotNull final ClassDesc descriptor) {
        final String descriptorText = Objects.requireNonNull(descriptor, "descriptor").descriptorString();
        final String internalName = descriptorText.substring(1, descriptorText.length() - 1);
        final int slash = internalName.lastIndexOf('/');
        final String packageName = slash < 0 ? "" : internalName.substring(0, slash).replace('/', '.');
        final String classPart = internalName.substring(slash + 1);
        final List<String> segments = this.options.nestedSeparator() == SignaturePrintOptions.NestedSeparator.DOT
                ? dotSegments(classPart) : List.of(classPart);
        final String flat = String.join(
                this.options.nestedSeparator() == SignaturePrintOptions.NestedSeparator.DOT ? "." : "$", segments);
        final String canonical = qualify(packageName, flat);
        final String binaryDotted = qualify(packageName, classPart);
        final String head = segments.getFirst();
        final Imports imports = this.options.imports();

        for (final String imported : imports.singleTypeImports()) {
            final String importedSimple = simpleName(imported);
            if ((canonical.equals(imported) || binaryDotted.equals(imported))
                    && this.safeHead(importedSimple, false, false)) {
                return importedSimple;
            }
            if (this.options.nestedSeparator() == SignaturePrintOptions.NestedSeparator.DOT
                    && canonical.startsWith(imported + ".")
                    && this.safeHead(importedSimple, false, false)) {
                return importedSimple + canonical.substring(imported.length());
            }
        }

        final String currentPackage = imports.currentPackage();
        if (currentPackage != null && currentPackage.equals(packageName)
                && this.safeHead(head, false, true)) {
            return flat;
        }

        final String lastSegment = segments.getLast();
        for (final String owner : imports.onDemandMemberTypes()) {
            if (canonical.equals(owner + "." + lastSegment)
                    && this.safeHead(lastSegment, true, true)) {
                return lastSegment;
            }
        }

        for (final String importedPackage : imports.onDemandPackages()) {
            if (packageName.equals(importedPackage) && this.safeHead(head, true, true)) {
                return flat;
            }
        }

        if (this.options.shortenJavaLang() && packageName.equals("java.lang")
                && this.safeHead(head, false, true)) {
            return flat;
        }
        return this.options.nestedSeparator() == SignaturePrintOptions.NestedSeparator.DOT
                ? canonical : binaryDotted;
    }

    /**
     * Tests whether a proposed leading simple name is unambiguous under one shortening route.
     *
     * @param head proposed leading name
     * @param rejectJavaLang whether an on-demand route must avoid java.lang names
     * @param rejectSingleImport whether the route can conflict with a single import
     * @return whether the route is safe
     */
    private boolean safeHead(@NotNull final String head,
            final boolean rejectJavaLang,
            final boolean rejectSingleImport) {
        if (this.shadows.contains(head)) {
            return false;
        }
        if (rejectSingleImport && this.singleImportNames.contains(head)) {
            return false;
        }
        return !rejectJavaLang || JavaLangTable.find(head) == null;
    }

    /**
     * Splits only dollar signs that can safely represent canonical member separators.
     *
     * @param classPart package-unqualified binary name
     * @return one or more non-empty display segments
     */
    @NotNull
    private static List<String> dotSegments(@NotNull final String classPart) {
        final List<String> segments = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < classPart.length(); index++) {
            if (classPart.charAt(index) != '$' || index == 0 || index == classPart.length() - 1
                    || classPart.charAt(index - 1) == '$' || classPart.charAt(index + 1) == '$'
                    || isAsciiDigit(classPart.charAt(index + 1))) {
                continue;
            }
            segments.add(classPart.substring(start, index));
            start = index + 1;
        }
        segments.add(classPart.substring(start));
        return List.copyOf(segments);
    }

    /**
     * Tests the locale-independent digit rule used for local and anonymous binary names.
     *
     * @param character candidate UTF-16 unit
     * @return whether the unit is an ASCII digit
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Prefixes a class part with a dotted package when one exists.
     *
     * @param packageName dotted package, possibly empty
     * @param classPart rendered class part
     * @return qualified or unnamed-package spelling
     */
    @NotNull
    private static String qualify(@NotNull final String packageName, @NotNull final String classPart) {
        return packageName.isEmpty() ? classPart : packageName + "." + classPart;
    }

    /**
     * Returns the last dotted segment of a configured import.
     *
     * @param dotted configured dotted name
     * @return text after the final dot
     */
    @NotNull
    private static String simpleName(@NotNull final String dotted) {
        return dotted.substring(dotted.lastIndexOf('.') + 1);
    }
}
