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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.code.internal.CodeGrammar;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Joins explicitly registered diagnostic-code spaces into immutable id, lint and group lookup tables.
 *
 * <p>A registry contains only the codes supplied to its {@link Builder}. It performs no class-path discovery. Retired
 * codes remain available because tools must continue to explain historical ids. Every returned list is unmodifiable
 * and has a deterministic total order: codes and lint-group members use {@link String#compareTo(String)} on
 * {@link DiagnosticCode#id()}, while spaces use the same ordering on {@link CodeSpace#key()}.
 *
 * <h2>Lookup</h2>
 * Exact ids are case-sensitive. A missed numeric-shaped query containing two to four ASCII letters and four ASCII
 * digits is retried with only its prefix folded to upper-case; identifier-form ids remain case-sensitive. Lint names
 * and groups are always exact and case-sensitive. Id, lint-name and group lookups use precomputed hash tables.
 *
 * <h2>Registry contract</h2>
 * A build rejects distinct space objects sharing a key, distinct code references sharing an id, duplicate lint names,
 * and a lint group equal to any lint name. A duplicate-id exception identifies each declaration by implementation
 * class, default severity and summary. Re-registering the same code reference is idempotent. A build does not verify
 * a code against its space, inspect message wording or read explanation resources.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codeRegistry :
 * final CodeRegistry registry = CodeRegistry.builder()
 *         .addEnum(ConfigCodes.class)
 *         .build();
 * final DiagnosticCode found = registry.find("mc2004");
 * return found + " " + registry.lints("configuration");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A built registry is immutable and thread-safe. A {@link Builder} is mutable, reusable and confined to one thread.
 * Each build copies and indexes the codes currently held by its builder, so later additions cannot affect an earlier
 * registry. Building is linear in the registered codes plus sorting; lookup never walks the code list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticCode
 * @see CodeSpace
 */
public final class CodeRegistry {

    /**
     * Shared registry with no spaces, codes or lint metadata.
     */
    @NotNull
    private static final CodeRegistry EMPTY = new CodeRegistry(
            Map.of(), Map.of(), Map.of(), List.of(), List.of());

    /**
     * Exact id lookup table.
     */
    @NotNull
    private final Map<String, DiagnosticCode> byId;

    /**
     * Exact lint-name lookup table.
     */
    @NotNull
    private final Map<String, DiagnosticCode> lintsByName;

    /**
     * Exact lint-name-or-group lookup table with id-sorted values.
     */
    @NotNull
    private final Map<String, List<DiagnosticCode>> lintsByNameOrGroup;

    /**
     * All registered codes sorted by id.
     */
    @NotNull
    private final List<DiagnosticCode> codes;

    /**
     * Distinct owning spaces sorted by key.
     */
    @NotNull
    private final List<CodeSpace> spaces;

    /**
     * Stores completed immutable indexes and ordered views.
     *
     * @param byId the exact id index
     * @param lintsByName the exact lint-name index
     * @param lintsByNameOrGroup the exact lint-name-or-group index
     * @param codes the id-sorted code list
     * @param spaces the key-sorted space list
     */
    private CodeRegistry(@NotNull final Map<String, DiagnosticCode> byId,
                         @NotNull final Map<String, DiagnosticCode> lintsByName,
                         @NotNull final Map<String, List<DiagnosticCode>> lintsByNameOrGroup,
                         @NotNull final List<DiagnosticCode> codes,
                         @NotNull final List<CodeSpace> spaces) {
        this.byId = Map.copyOf(byId);
        this.lintsByName = Map.copyOf(lintsByName);
        this.lintsByNameOrGroup = Map.copyOf(lintsByNameOrGroup);
        this.codes = List.copyOf(codes);
        this.spaces = List.copyOf(spaces);
    }

    /**
     * Returns the shared registry containing no codes.
     *
     * <p>A builder with no additions creates a distinct registry with the same observable lookup behaviour.
     *
     * @return the shared empty registry
     */
    @NotNull
    @Contract(pure = true)
    public static CodeRegistry empty() {
        return EMPTY;
    }

    /**
     * Starts a mutable reusable registry builder.
     *
     * @return a new builder with no registered codes
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Finds a code by exact id or by an ASCII case-insensitive numeric-form query.
     *
     * <p>The exact lookup runs first and allocates nothing. Only a miss with two to four ASCII letters followed by four
     * ASCII digits is normalized and retried. Identifier ids contain a colon and therefore never enter that retry.
     * Numeric suffix {@code 0000} is shape-compatible but normally misses because code spaces reject it.
     *
     * @param id the exact or numeric-form id to find
     * @return the registered code, or {@code null} when no id matches
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public DiagnosticCode find(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        final DiagnosticCode exact = this.byId.get(id);
        if (exact != null) {
            return exact;
        }
        final String normalized = CodeGrammar.upperCaseNumericId(id);
        return normalized == null ? null : this.byId.get(normalized);
    }

    /**
     * Finds the one code that declares an exact lint name.
     *
     * <p>Group names are not searched. Built registries guarantee that lint names are unique.
     *
     * @param lintName the case-sensitive lint name
     * @return the code declaring the name, or {@code null} when it is unknown
     * @throws NullPointerException if {@code lintName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public DiagnosticCode findLint(@NotNull final String lintName) {
        Objects.requireNonNull(lintName, "lintName");
        return this.lintsByName.get(lintName);
    }

    /**
     * Returns codes filed under an exact lint name or group.
     *
     * <p>A lint-name result contains one code. A group result contains every member sorted by id. A built registry
     * prevents one string from being both a lint name and a group, so those meanings are never combined.
     *
     * @param nameOrGroup the case-sensitive lint name or group
     * @return an unmodifiable id-sorted list, empty when the name is unknown
     * @throws NullPointerException if {@code nameOrGroup} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DiagnosticCode> lints(@NotNull final String nameOrGroup) {
        Objects.requireNonNull(nameOrGroup, "nameOrGroup");
        return this.lintsByNameOrGroup.getOrDefault(nameOrGroup, List.of());
    }

    /**
     * Returns distinct spaces that own at least one registered code.
     *
     * @return an unmodifiable list sorted by case-sensitive space key
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<CodeSpace> spaces() {
        return this.spaces;
    }

    /**
     * Returns all registered codes, including retired declarations.
     *
     * @return an unmodifiable list sorted by case-sensitive code id
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DiagnosticCode> codes() {
        return this.codes;
    }

    /**
     * Returns bounded registry cardinalities without listing code contents.
     *
     * @return text in the form {@code CodeRegistry[spaces=2, codes=37]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CodeRegistry[spaces=" + this.spaces.size() + ", codes=" + this.codes.size() + "]";
    }

    /**
     * Accumulates codes for deterministic validation and immutable indexing.
     *
     * <p>Addition methods retain codes in caller iteration order. They perform only null and enum-shape checks;
     * structural conflicts are reported by {@link #build()}, after all codes are available. Accessor ordering in a
     * built registry
     * is independent of addition order. A conflict message that names a first and second declaration follows insertion
     * order and includes each declaration's implementation class, default severity and summary. The builder is reusable
     * and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Codes accumulated in caller-supplied order.
         */
        @NotNull
        private final List<DiagnosticCode> added = new ArrayList<>();

        /**
         * Creates an empty builder for the public factory.
         */
        private Builder() {
        }

        /**
         * Appends one code for the next build.
         *
         * @param code the code to register
         * @return this builder
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder add(@NotNull final DiagnosticCode code) {
            this.added.add(Objects.requireNonNull(code, "code"));
            return this;
        }

        /**
         * Appends a collection once in its iteration order without retaining the collection.
         *
         * <p>The built registry's lists are sorted independently of the collection's iteration order.
         *
         * @param codes the codes to register
         * @return this builder
         * @throws NullPointerException if {@code codes} or one of its elements is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder addAll(@NotNull final Collection<? extends DiagnosticCode> codes) {
            Objects.requireNonNull(codes, "codes");
            for (final DiagnosticCode code : codes) {
                this.added.add(Objects.requireNonNull(code, "code"));
            }
            return this;
        }

        /**
         * Appends every constant of an explicitly supplied diagnostic-code enum in declaration order.
         *
         * <p>An empty enum adds nothing. A raw call that bypasses the generic bound and supplies a non-enum class is
         * rejected with an actionable exception.
         *
         * @param <E> the enum type implementing {@link DiagnosticCode}
         * @param codeEnum the enum class whose constants to register
         * @return this builder
         * @throws NullPointerException if {@code codeEnum} is {@code null}
         * @throws IllegalArgumentException if a raw call supplies a class that is not an enum class
         */
        @NotNull
        @Contract("_ -> this")
        public <E extends Enum<E> & DiagnosticCode> Builder addEnum(@NotNull final Class<E> codeEnum) {
            Objects.requireNonNull(codeEnum, "codeEnum");
            final E[] constants = codeEnum.getEnumConstants();
            if (constants == null) {
                throw new IllegalArgumentException("not an enum class: " + codeEnum.getName());
            }
            for (final E code : constants) {
                this.added.add(code);
            }
            return this;
        }

        /**
         * Validates current registrations and copies them into a distinct immutable registry.
         *
         * <p>Validation runs in four stable phases: space-key identity, code-id uniqueness, lint-name uniqueness and
         * lint-group disjointness from lint names. Re-adding the same code reference is idempotent; a distinct
         * reference with an already-seen id is rejected. The method does not mutate the builder, so later additions
         * and builds remain valid.
         *
         * @return a new immutable registry
         * @throws IllegalArgumentException if distinct spaces share a key, distinct code references share an id, lint
         *         names are duplicated, or a lint group is also a lint name
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        @SuppressWarnings("ReferenceEquality")
        public CodeRegistry build() {
            final Map<String, CodeSpace> spacesByKey = new LinkedHashMap<>();
            for (final DiagnosticCode code : this.added) {
                final CodeSpace space = code.space();
                final CodeSpace existing = spacesByKey.putIfAbsent(space.key(), space);
                if (existing != null && existing != space) {
                    throw new IllegalArgumentException(
                            "two distinct code spaces share the key " + space.key());
                }
            }

            final Map<String, DiagnosticCode> codesById = new LinkedHashMap<>();
            for (final DiagnosticCode code : this.added) {
                final DiagnosticCode existing = codesById.putIfAbsent(code.id(), code);
                if (existing != null && existing != code) {
                    throw new IllegalArgumentException(
                            "duplicate diagnostic code id " + code.id() + ": "
                                    + existing.getClass().getName() + "[severity=" + existing.defaultSeverity()
                                    + ", summary=" + existing.summary() + "] and "
                                    + code.getClass().getName() + "[severity=" + code.defaultSeverity()
                                    + ", summary=" + code.summary() + "]");
                }
            }

            final Map<String, DiagnosticCode> codesByLintName = new HashMap<>();
            for (final DiagnosticCode code : codesById.values()) {
                final LintInfo lint = code.lint();
                if (lint != null) {
                    final DiagnosticCode existing = codesByLintName.putIfAbsent(lint.name(), code);
                    if (existing != null) {
                        throw new IllegalArgumentException(
                                "duplicate lint name " + lint.name() + ": " + existing.id() + " and " + code.id());
                    }
                }
            }

            for (final DiagnosticCode code : codesById.values()) {
                final LintInfo lint = code.lint();
                if (lint != null && lint.group() != null) {
                    final DiagnosticCode owner = codesByLintName.get(lint.group());
                    if (owner != null) {
                        throw new IllegalArgumentException(
                                "lint group " + lint.group() + " is also the lint name of " + owner.id());
                    }
                }
            }

            final Map<String, List<DiagnosticCode>> mutableLintIndex = new HashMap<>();
            for (final DiagnosticCode code : codesById.values()) {
                final LintInfo lint = code.lint();
                if (lint != null) {
                    mutableLintIndex.computeIfAbsent(lint.name(), ignored -> new ArrayList<>()).add(code);
                    if (lint.group() != null) {
                        mutableLintIndex.computeIfAbsent(lint.group(), ignored -> new ArrayList<>()).add(code);
                    }
                }
            }
            final Map<String, List<DiagnosticCode>> lintIndex = new HashMap<>();
            for (final Map.Entry<String, List<DiagnosticCode>> entry : mutableLintIndex.entrySet()) {
                final List<DiagnosticCode> members = entry.getValue();
                members.sort(Comparator.comparing(DiagnosticCode::id));
                lintIndex.put(entry.getKey(), List.copyOf(members));
            }

            final List<DiagnosticCode> sortedCodes = new ArrayList<>(codesById.values());
            sortedCodes.sort(Comparator.comparing(DiagnosticCode::id));
            final List<CodeSpace> sortedSpaces = new ArrayList<>(spacesByKey.values());
            sortedSpaces.sort(Comparator.comparing(CodeSpace::key));
            return new CodeRegistry(codesById, codesByLintName, lintIndex, sortedCodes, sortedSpaces);
        }
    }
}
