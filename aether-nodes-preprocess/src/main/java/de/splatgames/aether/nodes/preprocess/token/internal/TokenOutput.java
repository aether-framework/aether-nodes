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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Carries trimmed token-session arrays across the internal-to-public construction boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TokenOutput {

    /**
     * Vocabulary defining all kind ids.
     */
    @NotNull private final Vocabulary vocabulary;
    /**
     * Lexer retained for later assembly.
     */
    @NotNull private final Lexer lexer;
    /**
     * Whole-root lexer options.
     */
    @NotNull private final LexOptions lexOptions;
    /**
     * Root unit and final EOF location.
     */
    @NotNull private final SourceUnit root;
    /**
     * Recorded provenance detail.
     */
    @NotNull private final ProvenanceDetail detail;
    /**
     * Kind ids including EOF.
     */
    @NotNull private final char[] kinds;
    /**
     * Public token flags including EOF.
     */
    @NotNull private final byte[] flags;
    /**
     * Internal assembly relation flags including EOF.
     */
    @NotNull private final byte[] assemblyFlags;
    /**
     * Public location unit ids.
     */
    @NotNull private final int[] locationUnits;
    /**
     * Public location starts.
     */
    @NotNull private final int[] locationStarts;
    /**
     * Public location ends.
     */
    @NotNull private final int[] locationEnds;
    /**
     * Spelling unit ids.
     */
    @NotNull private final int[] spellingUnits;
    /**
     * Spelling starts.
     */
    @NotNull private final int[] spellingStarts;
    /**
     * Spelling ends.
     */
    @NotNull private final int[] spellingEnds;
    /**
     * Root lexer diagnostics in output order.
     */
    @NotNull private final List<Diagnostic> diagnostics;
    /**
     * Output owners parallel to diagnostics.
     */
    @NotNull private final int[] diagnosticOwners;
    /**
     * Completed run report.
     */
    @NotNull private final PreprocessReport report;
    /**
     * Final macro environment.
     */
    @NotNull private final MacroTable macros;

    /**
     * Stores one fully trimmed immutable session result.
     *
     * @param vocabulary token vocabulary
     * @param lexer configured lexer
     * @param lexOptions whole-root lexer options
     * @param root live root unit
     * @param detail provenance detail
     * @param kinds kind ids including EOF
     * @param flags public flags including EOF
     * @param assemblyFlags internal assembly relation flags including EOF
     * @param locationUnits public location unit ids
     * @param locationStarts public location starts
     * @param locationEnds public location ends
     * @param spellingUnits spelling unit ids
     * @param spellingStarts spelling starts
     * @param spellingEnds spelling ends
     * @param diagnostics lexer diagnostics in output order
     * @param diagnosticOwners output owners parallel to diagnostics
     * @param report completed run report
     * @param macros final macro environment
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the parallel arrays have inconsistent lengths
     */
    public TokenOutput(@NotNull final Vocabulary vocabulary,
            @NotNull final Lexer lexer,
            @NotNull final LexOptions lexOptions,
            @NotNull final SourceUnit root,
            @NotNull final ProvenanceDetail detail,
            @NotNull final char[] kinds,
            @NotNull final byte[] flags,
            @NotNull final byte[] assemblyFlags,
            @NotNull final int[] locationUnits,
            @NotNull final int[] locationStarts,
            @NotNull final int[] locationEnds,
            @NotNull final int[] spellingUnits,
            @NotNull final int[] spellingStarts,
            @NotNull final int[] spellingEnds,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final int[] diagnosticOwners,
            @NotNull final PreprocessReport report,
            @NotNull final MacroTable macros) {
        this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        this.lexer = Objects.requireNonNull(lexer, "lexer");
        this.lexOptions = Objects.requireNonNull(lexOptions, "lexOptions");
        this.root = Objects.requireNonNull(root, "root");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.kinds = Objects.requireNonNull(kinds, "kinds");
        this.flags = Objects.requireNonNull(flags, "flags");
        this.assemblyFlags = Objects.requireNonNull(assemblyFlags, "assemblyFlags");
        this.locationUnits = Objects.requireNonNull(locationUnits, "locationUnits");
        this.locationStarts = Objects.requireNonNull(locationStarts, "locationStarts");
        this.locationEnds = Objects.requireNonNull(locationEnds, "locationEnds");
        this.spellingUnits = Objects.requireNonNull(spellingUnits, "spellingUnits");
        this.spellingStarts = Objects.requireNonNull(spellingStarts, "spellingStarts");
        this.spellingEnds = Objects.requireNonNull(spellingEnds, "spellingEnds");
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        this.diagnosticOwners = Objects.requireNonNull(diagnosticOwners, "diagnosticOwners");
        this.report = Objects.requireNonNull(report, "report");
        this.macros = Objects.requireNonNull(macros, "macros");
        final int size = kinds.length;
        if (size == 0 || flags.length != size || assemblyFlags.length != size
                || locationUnits.length != size || locationStarts.length != size || locationEnds.length != size
                || spellingUnits.length != size || spellingStarts.length != size || spellingEnds.length != size
                || diagnosticOwners.length != diagnostics.size()) {
            throw new IllegalArgumentException("token output arrays have inconsistent lengths");
        }
    }

    /**
     * Returns the token vocabulary.
     *
     * @return token vocabulary
     */
    @NotNull public Vocabulary vocabulary() { return this.vocabulary; }

    /**
     * Returns the configured lexer.
     *
     * @return configured lexer
     */
    @NotNull public Lexer lexer() { return this.lexer; }

    /**
     * Returns the whole-root lexer options.
     *
     * @return whole-root lexer options
     */
    @NotNull public LexOptions lexOptions() { return this.lexOptions; }

    /**
     * Returns the live root unit.
     *
     * @return live root unit
     */
    @NotNull public SourceUnit root() { return this.root; }

    /**
     * Returns the provenance detail.
     *
     * @return provenance detail
     */
    @NotNull public ProvenanceDetail detail() { return this.detail; }

    /**
     * Returns the kind-id array including EOF.
     *
     * @return kind-id array including EOF
     */
    @NotNull public char[] kinds() { return this.kinds; }

    /**
     * Returns the public flag array including EOF.
     *
     * @return public flag array including EOF
     */
    @NotNull public byte[] flags() { return this.flags; }

    /**
     * Returns internal assembly relation flags including EOF.
     *
     * @return assembly relation flags including EOF
     */
    @NotNull public byte[] assemblyFlags() { return this.assemblyFlags; }

    /**
     * Returns the location unit ids.
     *
     * @return location unit ids
     */
    @NotNull public int[] locationUnits() { return this.locationUnits; }

    /**
     * Returns the location starts.
     *
     * @return location starts
     */
    @NotNull public int[] locationStarts() { return this.locationStarts; }

    /**
     * Returns the location ends.
     *
     * @return location ends
     */
    @NotNull public int[] locationEnds() { return this.locationEnds; }

    /**
     * Returns the spelling unit ids.
     *
     * @return spelling unit ids
     */
    @NotNull public int[] spellingUnits() { return this.spellingUnits; }

    /**
     * Returns the spelling starts.
     *
     * @return spelling starts
     */
    @NotNull public int[] spellingStarts() { return this.spellingStarts; }

    /**
     * Returns the spelling ends.
     *
     * @return spelling ends
     */
    @NotNull public int[] spellingEnds() { return this.spellingEnds; }

    /**
     * Returns lexer diagnostics in output order.
     *
     * @return lexer diagnostics in output order
     */
    @NotNull public @Unmodifiable List<Diagnostic> diagnostics() { return this.diagnostics; }

    /**
     * Returns diagnostic owner indices.
     *
     * @return diagnostic owner indices
     */
    @NotNull public int[] diagnosticOwners() { return this.diagnosticOwners; }

    /**
     * Returns the completed report.
     *
     * @return completed report
     */
    @NotNull public PreprocessReport report() { return this.report; }

    /**
     * Returns the final macro environment.
     *
     * @return final macro environment
     */
    @NotNull public MacroTable macros() { return this.macros; }
}
