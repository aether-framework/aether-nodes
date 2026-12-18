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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Implements the call-scoped merge context and closes every accessor when strategy invocation ends.
 *
 * <p>Candidate membership is indexed by identity so equal definitions from distinct table entries remain distinct.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LeafMergeContext implements MergeContext {

    /**
     * Message used by every accessor after strategy return.
     */
    @NotNull
    private static final String CLOSED_MESSAGE = "merge context used after its merge call returned";

    /**
     * Owning resolver, including the effective-value seam.
     */
    @NotNull
    private final ConfigResolver resolver;

    /**
     * Normalized leaf path.
     */
    @NotNull
    private final ConfigPath path;

    /**
     * Candidates in ascending flat-record order.
     */
    @NotNull
    private final List<Definition> candidates;

    /**
     * Identity index used for membership checks and sorting.
     */
    @NotNull
    private final IdentityHashMap<Definition, Integer> positions;

    /**
     * Resolution diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Active resolution limits.
     */
    @NotNull
    private final ConfigLimits limits;

    /**
     * Whether the strategy invocation has ended.
     */
    private boolean closed;

    /**
     * Creates an open context for one leaf.
     *
     * @param resolver the owning resolver
     * @param path the normalized leaf path
     * @param candidates non-empty ascending candidates
     * @param diagnostics the resolution collector
     * @param limits the active limits
     * @throws NullPointerException if an argument or candidate is {@code null}
     * @throws IllegalArgumentException if {@code candidates} is empty
     */
    LeafMergeContext(@NotNull final ConfigResolver resolver,
            @NotNull final ConfigPath path,
            @NotNull final List<Definition> candidates,
            @NotNull final Diagnostics diagnostics,
            @NotNull final ConfigLimits limits
    ) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.path = Objects.requireNonNull(path, "path");
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("merge candidates must not be empty");
        }
        final List<Definition> copy = new ArrayList<>();
        final IdentityHashMap<Definition, Integer> indexes = new IdentityHashMap<>();
        int index = 0;
        for (final Definition candidate : candidates) {
            final Definition checked = Objects.requireNonNull(candidate, "candidates contains null at index " + index);
            copy.add(checked);
            indexes.put(checked, index);
            index++;
        }
        this.candidates = List.copyOf(copy);
        this.positions = indexes;
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Returns the normalized path while the call is active.
     *
     * @return the normalized leaf path
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public ConfigPath path() {
        this.checkOpen();
        return this.path;
    }

    /**
     * Returns ascending candidates while the call is active.
     *
     * @return the non-empty unmodifiable candidate list
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public @Unmodifiable List<Definition> candidates() {
        this.checkOpen();
        return this.candidates;
    }

    /**
     * Returns the resolution collector while the call is active.
     *
     * @return the open collector
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public Diagnostics diagnostics() {
        this.checkOpen();
        return this.diagnostics;
    }

    /**
     * Returns a candidate's effective value, forcing a deferred candidate through the resolution memo.
     *
     * <p>Forcing may run user code and may emit {@code AN1023}, {@code AN1024}, or {@code AN1026}; a reported failure
     * produces a poisoned unknown value.
     *
     * @param candidate a candidate compared by identity
     * @return the effective forced value
     * @throws NullPointerException if {@code candidate} is {@code null} or its computation returns {@code null}
     * @throws IllegalArgumentException if it is not a candidate
     * @throws IllegalStateException after strategy return or when user code aborts with that exception
     */
    @Override
    @NotNull
    public ConfigValue valueOf(@NotNull final Definition candidate) {
        this.checkOpen();
        Objects.requireNonNull(candidate, "candidate");
        if (!this.positions.containsKey(candidate)) {
            throw new IllegalArgumentException("definition is not a candidate for " + this.path);
        }
        return this.resolver.forcing.force(candidate, this.path);
    }

    /**
     * Returns active resolution limits while the call is active.
     *
     * @return the limits
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public ConfigLimits limits() {
        this.checkOpen();
        return this.limits;
    }

    /**
     * Reports candidate values that a strategy cannot reconcile.
     *
     * @param conflicting non-empty candidates, with identity duplicates ignored
     * @return proof of the emitted error
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if no candidate remains or an element is not a candidate
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public ErrorReported reportConflict(@NotNull final List<Definition> conflicting) {
        return this.reportConflict(conflicting, false);
    }

    /**
     * Reports a conflict with a note only when the strategy found another distinct value beyond its bounded listing.
     *
     * @param conflicting non-empty candidates, with identity duplicates ignored
     * @param hasUnlistedDistinctValues whether a distinct value was omitted from the listing
     * @return proof of the emitted error
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if no candidate remains or an element is not a candidate
     * @throws IllegalStateException after strategy return
     */
    @Override
    @SuppressWarnings({"CheckReturnValue", "ReferenceEquality"})
    @NotNull
    public ErrorReported reportConflict(@NotNull final List<Definition> conflicting,
            final boolean hasUnlistedDistinctValues
    ) {
        this.checkOpen();
        Objects.requireNonNull(conflicting, "conflicting");
        final IdentityHashMap<Definition, Boolean> seen = new IdentityHashMap<>();
        final List<Definition> checked = new ArrayList<>();
        int index = 0;
        for (final Definition definition : conflicting) {
            final Definition candidate = Objects.requireNonNull(
                    definition, "conflicting contains null at index " + index);
            if (!this.positions.containsKey(candidate)) {
                throw new IllegalArgumentException("conflicting definition is not a candidate for " + this.path);
            }
            if (seen.put(candidate, Boolean.TRUE) == null) {
                checked.add(candidate);
            }
            index++;
        }
        if (checked.isEmpty()) {
            throw new IllegalArgumentException("conflicting definitions must not be empty");
        }
        checked.sort(Comparator.comparingInt(this.positions::get));
        final Definition primary = checked.getLast();
        final Span primarySpan = valueAnchor(primary);
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitConfigCodes.CONFLICTING_VALUES,
                primarySpan,
                KitConfigCodes.CONFLICTING_VALUES.template().bind(Arg.code("path", this.path.toString())));
        final String primaryText = "set to " + this.resolver.describe(primary) + " here";
        if (primarySpan == null) {
            builder.note(primaryText);
        } else {
            builder.primaryLabel(primaryText);
        }
        for (final Definition candidate : checked) {
            if (candidate == primary) {
                continue;
            }
            final String text = "also set to " + this.resolver.describe(candidate) + " here";
            addSupporting(builder, primarySpan, valueAnchor(candidate), text);
        }
        for (final Definition candidate : checked) {
            final String description = candidate.description() == null ? "" : ": " + candidate.description();
            builder.note(this.resolver.describe(candidate)
                    + " from layer " + candidate.layer().name() + " (rank " + candidate.layer().rank()
                    + ") with priority " + candidate.priority() + description);
        }
        if (hasUnlistedDistinctValues) {
            builder.note("further definitions with other values are not listed");
        }
        return builder.emitError();
    }

    /**
     * Reports one operation unsupported by a stable strategy name.
     *
     * @param candidate the unsupported candidate
     * @param strategyName the non-blank stable name
     * @return proof of the emitted error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the definition is not a candidate or the name is blank
     * @throws IllegalStateException after strategy return
     */
    @Override
    @NotNull
    public ErrorReported reportUnsupported(@NotNull final Definition candidate,
            @NotNull final String strategyName
    ) {
        this.checkOpen();
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(strategyName, "strategyName");
        if (!this.positions.containsKey(candidate)) {
            throw new IllegalArgumentException("definition is not a candidate for " + this.path);
        }
        if (strategyName.isBlank()) {
            throw new IllegalArgumentException("strategyName must not be blank");
        }
        return this.diagnostics.error(
                KitConfigCodes.UNSUPPORTED_OPERATION,
                siteAnchor(candidate),
                Arg.code("strategy", strategyName),
                Arg.keyword("operation", candidate.operation().name()),
                Arg.code("path", this.path.toString()));
    }

    /**
     * Closes the context permanently after the strategy call.
     */
    void close() {
        this.closed = true;
    }

    /**
     * Rejects access after the strategy invocation has ended.
     *
     * @throws IllegalStateException when closed
     */
    private void checkOpen() {
        if (this.closed) {
            throw new IllegalStateException(CLOSED_MESSAGE);
        }
    }

    /**
     * Adds a supporting occurrence as a secondary label or note according to primary-location availability.
     *
     * @param builder the diagnostic builder
     * @param primary the primary location, or {@code null}
     * @param supporting the supporting location, or {@code null}
     * @param text the occurrence text
     */
    @SuppressWarnings("CheckReturnValue")
    private static void addSupporting(@NotNull final DiagnosticBuilder builder,
            @Nullable final Span primary,
            @Nullable final Span supporting,
            @NotNull final String text
    ) {
        if (supporting == null) {
            builder.note(text);
        } else if (primary == null) {
            builder.note(supporting, text);
        } else {
            builder.secondary(supporting, text);
        }
    }

    /**
     * Selects a value-oriented anchor.
     *
     * @param definition the definition to inspect
     * @return value, complete, or key site, or {@code null}
     */
    @Nullable
    private static Span valueAnchor(@NotNull final Definition definition) {
        if (definition.valueSite() != null) {
            return definition.valueSite();
        }
        if (definition.site() != null) {
            return definition.site();
        }
        return definition.keySite();
    }

    /**
     * Selects a whole-definition-oriented anchor.
     *
     * @param definition the definition to inspect
     * @return complete, key, or value site, or {@code null}
     */
    @Nullable
    private static Span siteAnchor(@NotNull final Definition definition) {
        if (definition.site() != null) {
            return definition.site();
        }
        if (definition.keySite() != null) {
            return definition.keySite();
        }
        return definition.valueSite();
    }
}
