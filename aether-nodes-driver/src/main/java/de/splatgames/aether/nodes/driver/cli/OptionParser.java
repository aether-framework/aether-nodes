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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Parses a flat token stream against one immutable option declaration.
 *
 * <p>The parser retains token order separately from identity lookup so repeated values, operands, diagnostics, and
 * suggestions remain deterministic. Work per token is bounded by the declaration size and edit-distance limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OptionParser {

    /**
     * Maximum typo distance that produces a suggestion.
     */
    private static final int SUGGESTION_LIMIT = 2;

    /**
     * Prevents construction of the stateless parser.
     */
    private OptionParser() {
    }

    /**
     * Parses every expanded token and selects the highest-priority outcome.
     *
     * @param optionSet declaration used for lookup and validation
     * @param arguments expanded token stream
     * @return parsed, informational, or invalid outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ParseOutcome parse(@NotNull final OptionSet optionSet,
            @NotNull final ExpandedArguments arguments) {
        Objects.requireNonNull(optionSet, "optionSet");
        Objects.requireNonNull(arguments, "arguments");
        final List<OptionValue<?>> occurrences = new ArrayList<>();
        final List<String> operands = new ArrayList<>();
        final List<ValueOrigin> operandOrigins = new ArrayList<>();
        final List<Diagnostic> diagnostics = new ArrayList<>(arguments.diagnostics().all());
        final IdentityHashMap<OptionKey<?>, Integer> retainedCounts = new IdentityHashMap<>();
        boolean optionsEnded = false;
        for (int index = 0; index < arguments.arguments().size(); index++) {
            final String token = arguments.arguments().get(index);
            final ValueOrigin origin = arguments.origins().get(index);
            if (optionsEnded) {
                operands.add(token);
                operandOrigins.add(origin);
                continue;
            }
            if (token.equals("--")) {
                optionsEnded = true;
                continue;
            }
            if (token.equals("-") || !token.startsWith("-")) {
                operands.add(token);
                operandOrigins.add(origin);
                continue;
            }
            if (token.startsWith("--")) {
                final int equals = token.indexOf('=');
                final String spelling = equals < 0 ? token : token.substring(0, equals);
                final String attached = equals < 0 ? null : token.substring(equals + 1);
                final OptionKey<?> key = optionSet.findSpelling(spelling);
                if (key == null) {
                    diagnostics.add(CliDiagnostics.unknown(
                            spelling, origin, suggestion(optionSet, spelling)));
                    continue;
                }
                final boolean positive = key.longName().equals(spelling) || key.aliases().contains(spelling);
                if (!positive) {
                    if (attached != null) {
                        diagnostics.add(CliDiagnostics.unexpectedValue(spelling, origin));
                    } else {
                        retain(key, Boolean.FALSE, origin, occurrences, retainedCounts, diagnostics);
                    }
                    continue;
                }
                if (key.isFlag()) {
                    final String raw = attached == null ? "true" : attached;
                    parseAndRetain(
                            key, raw, spelling, origin, occurrences, retainedCounts, diagnostics);
                    continue;
                }
                if (attached != null) {
                    parseAndRetain(
                            key, attached, spelling, origin, occurrences, retainedCounts, diagnostics);
                    continue;
                }
                if (index + 1 >= arguments.arguments().size()) {
                    diagnostics.add(CliDiagnostics.missingValue(spelling, origin));
                    continue;
                }
                index++;
                final String raw = arguments.arguments().get(index);
                parseAndRetain(key, raw, spelling, origin, occurrences, retainedCounts, diagnostics);
                continue;
            }
            final OptionKey<?> exact = token.length() == 2 ? optionSet.findSpelling(token) : null;
            if (exact != null) {
                if (exact.isFlag()) {
                    retain(exact, Boolean.TRUE, origin, occurrences, retainedCounts, diagnostics);
                } else if (index + 1 >= arguments.arguments().size()) {
                    diagnostics.add(CliDiagnostics.missingValue(token, origin));
                } else {
                    index++;
                    final String raw = arguments.arguments().get(index);
                    parseAndRetain(exact, raw, token, origin, occurrences, retainedCounts, diagnostics);
                }
                continue;
            }
            final OptionKey<?> adjacent = token.length() > 2 ? optionSet.findAdjacent(token.charAt(1)) : null;
            if (adjacent != null) {
                parseAndRetain(
                        adjacent, token.substring(2), token.substring(0, 2), origin,
                        occurrences, retainedCounts, diagnostics);
                continue;
            }
            final int equals = token.indexOf('=');
            final String spelling = equals < 0 ? token : token.substring(0, equals);
            diagnostics.add(CliDiagnostics.unknown(token, origin, suggestion(optionSet, spelling)));
        }

        final OptionValues options = new OptionValues(optionSet, occurrences, operands, operandOrigins);
        if (!diagnostics.isEmpty()) {
            return new ParseOutcome.Invalid(DiagnosticList.of(diagnostics), options);
        }
        final ParseOutcome information = informationOutcome(optionSet, options);
        if (information != null) {
            return information;
        }
        for (final OptionKey<?> key : optionSet.keys()) {
            if (key.isRequired() && !isEffectivelyGiven(key, options, retainedCounts)) {
                diagnostics.add(CliDiagnostics.missingRequired(key.longName()));
            }
        }
        for (final OptionSet.Conflict conflict : optionSet.conflicts()) {
            if (isEffectivelyGiven(conflict.first(), options, retainedCounts)
                    && isEffectivelyGiven(conflict.second(), options, retainedCounts)) {
                diagnostics.add(CliDiagnostics.conflicting(
                        conflict.first().longName(), conflict.second().longName()));
            }
        }
        return diagnostics.isEmpty()
                ? new ParseOutcome.Parsed(options)
                : new ParseOutcome.Invalid(DiagnosticList.of(diagnostics), options);
    }

    /**
     * Parses raw text through a key's typed parser and retains successful values.
     *
     * @param key matched key
     * @param raw raw value text
     * @param spelling option spelling shown in diagnostics
     * @param origin origin of the option spelling
     * @param occurrences retained global occurrences
     * @param retainedCounts retained count by key identity
     * @param diagnostics diagnostics in output order
     */
    private static void parseAndRetain(@NotNull final OptionKey<?> key,
            @NotNull final String raw,
            @NotNull final String spelling,
            @NotNull final ValueOrigin origin,
            @NotNull final List<OptionValue<?>> occurrences,
            @NotNull final IdentityHashMap<OptionKey<?>, Integer> retainedCounts,
            @NotNull final List<Diagnostic> diagnostics) {
        final ParsedValue<?> parsed = key.parser().parse(raw);
        switch (parsed) {
            case ParsedValue.Ok<?> ok -> retain(
                    key, ok.value(), origin, occurrences, retainedCounts, diagnostics);
            case ParsedValue.Invalid<?> invalid -> diagnostics.add(CliDiagnostics.invalidValue(
                    raw, spelling, invalid.reason(), origin));
        }
    }

    /**
     * Applies repetition policy and assigns the next retained sequence number.
     *
     * @param key matched key
     * @param value typed value
     * @param origin origin of the option spelling
     * @param occurrences retained global occurrences
     * @param retainedCounts retained count by key identity
     * @param diagnostics diagnostics in output order
     * @throws NullPointerException if {@code value} is {@code null}
     */
    private static void retain(@NotNull final OptionKey<?> key,
            @NotNull final Object value,
            @NotNull final ValueOrigin origin,
            @NotNull final List<OptionValue<?>> occurrences,
            @NotNull final IdentityHashMap<OptionKey<?>, Integer> retainedCounts,
            @NotNull final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(value, "value");
        final int count = retainedCounts.getOrDefault(key, 0);
        if (key.repetition() == Repetition.ERROR && count > 0) {
            diagnostics.add(CliDiagnostics.repeated(key.longName(), origin));
            return;
        }
        occurrences.add(optionValue(key, value, origin, occurrences.size()));
        retainedCounts.put(key, count + 1);
    }

    /**
     * Bridges a wildcard declaration to its invariant typed occurrence.
     *
     * @param <T> option value type
     * @param key matched key
     * @param value parser-produced value
     * @param origin occurrence origin
     * @param sequence global sequence
     * @return typed occurrence
     */
    @NotNull
    private static <T> OptionValue<T> optionValue(@NotNull final OptionKey<T> key,
            @NotNull final Object value,
            @NotNull final ValueOrigin origin,
            final int sequence) {
        @SuppressWarnings("unchecked") final T typed = (T) value;
        return new OptionValue<>(key, typed, origin, sequence);
    }

    /**
     * Selects a successful information request in documented precedence order.
     *
     * @param optionSet parsed declaration
     * @param options parsed values
     * @return information outcome, or {@code null} for an ordinary command line
     */
    @Nullable
    private static ParseOutcome informationOutcome(@NotNull final OptionSet optionSet,
            @NotNull final ParsedOptions options) {
        if (optionSet.contains(StandardOptions.HELP_ADVANCED)
                && Boolean.TRUE.equals(options.find(StandardOptions.HELP_ADVANCED))) {
            return new ParseOutcome.Help(HelpVisibility.ADVANCED, options);
        }
        if (optionSet.contains(StandardOptions.HELP)
                && Boolean.TRUE.equals(options.find(StandardOptions.HELP))) {
            return new ParseOutcome.Help(HelpVisibility.STANDARD, options);
        }
        if (optionSet.contains(StandardOptions.VERSION)
                && Boolean.TRUE.equals(options.find(StandardOptions.VERSION))) {
            return new ParseOutcome.Version(options);
        }
        if (optionSet.contains(StandardOptions.EXPLAIN)) {
            final String code = options.find(StandardOptions.EXPLAIN);
            if (code != null) {
                return new ParseOutcome.Explain(code, options);
            }
        }
        return null;
    }

    /**
     * Tests the conflict notion of given, including an effectively true flag.
     *
     * @param key conflict key
     * @param options parsed values
     * @param retainedCounts retained count by key identity
     * @return whether the key activates a conflict
     */
    private static boolean isEffectivelyGiven(@NotNull final OptionKey<?> key,
            @NotNull final ParsedOptions options,
            @NotNull final IdentityHashMap<OptionKey<?>, Integer> retainedCounts) {
        if (!retainedCounts.containsKey(key)) {
            return false;
        }
        return !key.isFlag() || Boolean.TRUE.equals(findUnchecked(options, key));
    }

    /**
     * Bridges a wildcard declaration to typed effective-value lookup.
     *
     * @param options parsed values
     * @param key member key
     * @return effective value, or {@code null}
     */
    @Nullable
    private static Object findUnchecked(@NotNull final ParsedOptions options,
            @NotNull final OptionKey<?> key) {
        return options.find(key);
    }

    /**
     * Finds the closest visible spelling with deterministic lexical tie breaking.
     *
     * @param optionSet declaration containing candidates
     * @param unknown unknown name without attached value
     * @return closest candidate within two edits, or {@code null}
     */
    @Nullable
    private static String suggestion(@NotNull final OptionSet optionSet,
            @NotNull final String unknown) {
        String best = null;
        int bestDistance = SUGGESTION_LIMIT + 1;
        for (final String candidate : optionSet.suggestionCandidates()) {
            final int distance = EditDistance.distance(unknown, candidate, SUGGESTION_LIMIT);
            if (distance < bestDistance
                    || distance == bestDistance && distance <= SUGGESTION_LIMIT
                    && (best == null || candidate.compareTo(best) < 0)) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return bestDistance <= SUGGESTION_LIMIT ? best : null;
    }
}
