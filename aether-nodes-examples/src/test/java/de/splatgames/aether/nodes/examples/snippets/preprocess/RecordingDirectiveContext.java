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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalState;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveContext;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.IncludeService;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.Set;

/**
 * Supplies real source and diagnostics collaborators to compiled directive snippets.
 *
 * <p>Only operations exercised by the examples are implemented; accidental access to engine-owned services fails
 * immediately. Instances are confined to one test method.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingDirectiveContext implements DirectiveContext {

    /**
     * Fixed definition set used by snippet tests.
     */
    private static final Set<String> DEFINITIONS = Set.of("FEATURE", "DEBUG");

    /**
     * Stores the exact callback source unit.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Stores the open diagnostics collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Creates a callback context for one source unit.
     *
     * @param unit the exact callback source unit
     * @param diagnostics the open diagnostics collector
     * @throws NullPointerException if an argument is {@code null}
     */
    RecordingDirectiveContext(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics) {
        this.unit = Objects.requireNonNull(unit, "unit");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
    }

    /**
     * Returns the callback unit's source map.
     *
     * @return the live source map
     */
    @NotNull
    @Override
    public SourceMap sources() {
        return this.unit.map();
    }

    /**
     * Returns the supplied diagnostics collector.
     *
     * @return the open collector
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the supplied callback unit.
     *
     * @return the exact unit
     */
    @NotNull
    @Override
    public SourceUnit currentUnit() {
        return this.unit;
    }

    /**
     * Returns finite default preprocessing limits.
     *
     * @return the shared defaults
     */
    @NotNull
    @Override
    public PreprocessLimits limits() {
        return PreprocessLimits.defaults();
    }

    /**
     * Returns the non-cancelling signal.
     *
     * @return {@link Cancellation#NONE}
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        return Cancellation.NONE;
    }

    /**
     * Tests the fixed example definition set.
     *
     * @param name the queried name
     * @return {@code true} for {@code FEATURE} or {@code DEBUG}
     */
    @Override
    public boolean isDefined(@NotNull final String name) {
        return DEFINITIONS.contains(Objects.requireNonNull(name, "name"));
    }

    /**
     * Rejects conditional-state access not used by the snippets.
     *
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public ConditionalState conditionals() {
        throw new UnsupportedOperationException("conditionals");
    }

    /**
     * Rejects include-service access not used by the snippets.
     *
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public IncludeService includes() {
        throw new UnsupportedOperationException("includes");
    }

    /**
     * Rejects line remapping not used by the snippets.
     *
     * @param line the unused directive line
     * @param nextLine the unused next line
     * @param presentedName the unused display name
     * @throws UnsupportedOperationException always
     */
    @Override
    public void remapLines(@NotNull final DirectiveLine line,
            @Range(from = 1, to = Integer.MAX_VALUE) final int nextLine,
            @Nullable final String presentedName) {
        throw new UnsupportedOperationException("remapLines");
    }

    /**
     * Rejects presumed-line queries not used by the snippets.
     *
     * @param line the unused directive line
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    @Range(from = 1, to = Integer.MAX_VALUE)
    public int presumedLine(@NotNull final DirectiveLine line) {
        throw new UnsupportedOperationException("presumedLine");
    }
}
