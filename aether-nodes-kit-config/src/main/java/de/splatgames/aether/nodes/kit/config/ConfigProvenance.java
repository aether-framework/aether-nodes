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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Explains which definitions formed a resolved value and which definitions they superseded.
 *
 * <p>The winner is the definition treated as primary by the selected merge strategy. Contributors are ordered by
 * ascending definition order, overridden definitions by descending order. A clear is present only when it removed an
 * earlier candidate before the surviving value was formed.
 *
 * <p>{@link #describe(SourceMap)} produces one bounded line per relevant definition. It maps known source units to
 * one-based code-point line and column positions and preserves an explicit unit-and-range fallback when a unit is
 * absent.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configProvenance :
 * final SourceMap sources = SourceMap.create();
 * final var systemFile = sources.addRoot(SourceText.of("system.conf", "port=8080\n"));
 * final var userFile = sources.addRoot(SourceText.of("user.conf", "port=9090\n"));
 * final Layer system = Layer.of("system", 0);
 * final Layer user = Layer.of("user", 10);
 * final Definition systemPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(8080))
 *         .layer(system)
 *         .site(Span.of(systemFile.id(), 0, 9))
 *         .build();
 * final Definition userPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(9090))
 *         .layer(user)
 *         .site(Span.of(userFile.id(), 0, 9))
 *         .build();
 * final ConfigProvenance provenance = LayeredConfig.builder()
 *         .define(systemPort)
 *         .define(userPort)
 *         .build()
 *         .resolve()
 *         .configOrThrow()
 *         .find(ConfigPath.of("port"))
 *         .provenance();
 * final List<String> explanation = provenance.describe(sources);
 * // explanation.get(0) -> set at user.conf:1:1 (layer user, priority NORMAL(0))
 * // explanation.get(1) -> overrides at system.conf:1:1 (layer system, priority NORMAL(0))
 * }
 * <!-- @formatter:on -->
 *
 * <p>Provenance values are immutable and thread-safe. Structural equality includes the kind, winner, both ordered
 * lists,
 * and optional clear.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolvedEntry
 */
public final class ConfigProvenance {

    /**
     * Classifies how surviving candidates produced a leaf value.
     *
     * <p>The set is closed and intended for exhaustive switches. A single value has one candidate, overridden has one
     * selected winner and losing candidates, accumulated builds a list, unified records agreement, and conflict
     * carries a
     * poisoned unknown value after incompatible candidates.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * Exactly one candidate supplied the value.
         */
        SINGLE,
        /**
         * One candidate won over other surviving definitions.
         */
        OVERRIDDEN,
        /**
         * Contributions were appended into one value.
         */
        ACCUMULATED,
        /**
         * Several definitions agreed on one value.
         */
        UNIFIED,
        /**
         * Candidate definitions could not be merged.
         */
        CONFLICT
    }

    /**
     * Provenance classification.
     */
    @NotNull
    private final Kind kind;

    /**
     * Definition selected as the primary winner.
     */
    @NotNull
    private final Definition winner;

    /**
     * Definitions that directly formed the value, ascending.
     */
    @NotNull
    private final List<Definition> contributors;

    /**
     * Definitions superseded by the value, descending.
     */
    @NotNull
    private final List<Definition> overridden;

    /**
     * Greatest applicable clear that removed an earlier candidate.
     */
    @Nullable
    private final Definition clearedBy;

    /**
     * Cached deterministic structural hash, with zero as the uncomputed sentinel.
     */
    private int hash;

    /**
     * Creates validated provenance from engine-owned ordered lists.
     *
     * @param kind the provenance classification
     * @param winner the primary winning definition
     * @param contributors definitions that formed the value in ascending order
     * @param overridden definitions superseded by the value in descending order
     * @param clearedBy the applicable clear, or {@code null}
     * @throws NullPointerException if a required argument or list element is {@code null}
     */
    ConfigProvenance(@NotNull final Kind kind,
            @NotNull final Definition winner,
            @NotNull final List<Definition> contributors,
            @NotNull final List<Definition> overridden,
            @Nullable final Definition clearedBy
    ) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.winner = Objects.requireNonNull(winner, "winner");
        this.contributors = copyDefinitions(contributors, "contributors");
        this.overridden = copyDefinitions(overridden, "overridden");
        this.clearedBy = clearedBy;
    }

    /**
     * Returns how candidates produced the resolved value.
     *
     * @return the closed provenance classification
     */
    @Contract(pure = true)
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the definition selected as the primary result.
     *
     * @return the winning definition
     */
    @Contract(pure = true)
    @NotNull
    public Definition winner() {
        return this.winner;
    }

    /**
     * Returns definitions that directly formed the value.
     *
     * @return the unmodifiable ascending list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> contributors() {
        return this.contributors;
    }

    /**
     * Returns surviving definitions superseded by the value.
     *
     * @return the unmodifiable descending list
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> overridden() {
        return this.overridden;
    }

    /**
     * Returns the greatest applicable clear that removed an earlier candidate.
     *
     * @return the clear definition, or {@code null} when no clear affected the leaf
     */
    @Contract(pure = true)
    @Nullable
    public Definition clearedBy() {
        return this.clearedBy;
    }

    /**
     * Describes winner selection, contributors, overridden definitions, and an applicable clear.
     *
     * <p>The first line summarizes the provenance kind. Accumulated, unified, and conflicting values then list every
     * contributor in ascending order. Every form lists overridden definitions in descending order and the clear last.
     * Source positions are one-based and count columns in Unicode code points.
     *
     * @param map the source map used to convert definition spans to file locations
     * @return an unmodifiable list with at most one line per participating definition plus the summary
     * @throws NullPointerException if {@code map} is {@code null}
     * @throws IllegalArgumentException if source mapping encounters a removed or unsealed scratch unit
     */
    @NotNull
    public @Unmodifiable List<String> describe(@NotNull final SourceMap map) {
        Objects.requireNonNull(map, "map");
        final List<String> lines = new ArrayList<>();
        switch (this.kind) {
            case SINGLE, OVERRIDDEN -> lines.add(verb(this.winner) + location(this.winner, map)
                    + attributes(this.winner));
            case ACCUMULATED -> lines.add("accumulated from " + definitionCount(this.contributors.size()));
            case UNIFIED -> lines.add("unified from " + definitionCount(this.contributors.size()));
            case CONFLICT -> lines.add("conflicting definitions");
        }
        if (this.kind == Kind.ACCUMULATED || this.kind == Kind.UNIFIED || this.kind == Kind.CONFLICT) {
            for (final Definition contributor : this.contributors) {
                lines.add("  " + verb(contributor) + location(contributor, map) + attributes(contributor));
            }
        }
        for (final Definition definition : this.overridden) {
            lines.add("overrides" + location(definition, map) + attributes(definition));
        }
        if (this.clearedBy != null) {
            lines.add("after clear" + location(this.clearedBy, map) + attributes(this.clearedBy));
        }
        return List.copyOf(lines);
    }

    /**
     * Compares every provenance component, including list order.
     *
     * @param other the candidate value
     * @return {@code true} when all provenance state is structurally equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ConfigProvenance provenance
                && this.kind == provenance.kind
                && this.winner.equals(provenance.winner)
                && this.contributors.equals(provenance.contributors)
                && this.overridden.equals(provenance.overridden)
                && Objects.equals(this.clearedBy, provenance.clearedBy));
    }

    /**
     * Returns a cached deterministic structural hash.
     *
     * @return the hash of every equality component
     */
    @Override
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.hash;
        if (result == 0) {
            result = this.kind.ordinal();
            result = 31 * result + this.winner.hashCode();
            result = 31 * result + this.contributors.hashCode();
            result = 31 * result + this.overridden.hashCode();
            result = 31 * result + Objects.hashCode(this.clearedBy);
            this.hash = result;
        }
        return result;
    }

    /**
     * Returns a bounded summary without rendering definition values.
     *
     * @return the kind, winner sequence, and list counts
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ConfigProvenance[" + this.kind + ", winner sequence " + this.winner.sequence() + ", "
                + count(this.contributors.size(), "contributor") + ", "
                + count(this.overridden.size(), "overridden") + "]";
    }

    /**
     * Copies a definition list by iteration and validates the retained snapshot.
     *
     * @param definitions the source list
     * @param name the parameter name used in failures
     * @return an unmodifiable copy
     * @throws NullPointerException if the list or an entry is {@code null}
     */
    @NotNull
    private static List<Definition> copyDefinitions(@NotNull final List<Definition> definitions,
            @NotNull final String name
    ) {
        Objects.requireNonNull(definitions, name);
        final List<Definition> copy = new ArrayList<>();
        int index = 0;
        for (final Definition definition : definitions) {
            copy.add(Objects.requireNonNull(definition, name + " contains null at index " + index));
            index++;
        }
        return List.copyOf(copy);
    }

    /**
     * Formats a definition count with its singular or plural noun.
     *
     * @param size the non-negative count
     * @return text such as {@code 1 definition} or {@code 2 definitions}
     */
    @NotNull
    private static String definitionCount(final int size) {
        return count(size, "definition");
    }

    /**
     * Formats a non-negative count and noun.
     *
     * @param size the count
     * @param noun the singular noun
     * @return count, space, and correctly pluralized noun
     */
    @NotNull
    private static String count(final int size, @NotNull final String noun) {
        return size + " " + noun + (size == 1 || "overridden".equals(noun) ? "" : "s");
    }

    /**
     * Returns the user-facing verb for a definition operation.
     *
     * @param definition the definition to classify
     * @return {@code set}, {@code appended}, or {@code cleared}
     */
    @NotNull
    private static String verb(@NotNull final Definition definition) {
        return switch (definition.operation()) {
            case SET -> "set";
            case APPEND -> "appended";
            case CLEAR -> "cleared";
        };
    }

    /**
     * Formats a definition's optional source location.
     *
     * @param definition the definition carrying source sites
     * @param map the source map
     * @return an empty string, mapped file location, or explicit unknown-unit range
     */
    @NotNull
    private static String location(@NotNull final Definition definition, @NotNull final SourceMap map) {
        final Span span = preferredSite(definition);
        if (span == null) {
            return "";
        }
        if (map.findUnit(span.unit()) == null) {
            return " at (" + span.unit().index() + " " + span.start() + ".." + span.end() + ")";
        }
        final var fileSpan = map.fileLocation(span);
        final var unit = map.unit(fileSpan.unit());
        final var lineColumn = unit.text().lines().lineColumn(fileSpan.start(), ColumnUnit.CODE_POINT);
        return " at " + unit.name() + ":" + (lineColumn.line() + 1) + ":" + (lineColumn.column() + 1);
    }

    /**
     * Selects the complete, key, or value site used by provenance prose.
     *
     * @param definition the definition to inspect
     * @return the preferred site, or {@code null}
     */
    @Nullable
    private static Span preferredSite(@NotNull final Definition definition) {
        if (definition.site() != null) {
            return definition.site();
        }
        if (definition.keySite() != null) {
            return definition.keySite();
        }
        return definition.valueSite();
    }

    /**
     * Formats layer, priority, and optional description attribution.
     *
     * @param definition the definition to attribute
     * @return one parenthesized attribution suffix
     */
    @NotNull
    private static String attributes(@NotNull final Definition definition) {
        final String description = definition.description() == null ? "" : ": " + definition.description();
        return " (layer " + definition.layer().name() + ", priority " + definition.priority() + ")" + description;
    }
}
