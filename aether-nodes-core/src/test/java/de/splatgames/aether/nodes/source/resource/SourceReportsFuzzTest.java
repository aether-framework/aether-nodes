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

package de.splatgames.aether.nodes.source.resource;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimit;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes source diagnostic conversion for totality, one-line output and determinism.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceReportsFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary source outcomes convert deterministically without multiline headlines")
    @SuppressWarnings("EnumOrdinal")
    void conversionInvariants(@NotNull final FuzzedDataProvider data) {
        final ConversionInput input = consumeInput(data);

        final ConversionResult first = convert(input);
        final ConversionResult second = convert(input);

        if (first.misuse() != second.misuse()) {
            throw new AssertionError("repeated conversion disagreed about success-variant misuse");
        }
        if (!first.rawMessages().equals(second.rawMessages())) {
            throw new AssertionError("repeated conversion produced different raw messages");
        }
        if (first.misuse()) {
            if (!first.diagnostics().isEmpty()) {
                throw new AssertionError("success-variant misuse emitted a diagnostic");
            }
            return;
        }

        final int expectedSize = input.operation() == 1 && !input.flag() ? 0 : 1;
        if (first.diagnostics().size() != expectedSize) {
            throw new AssertionError("conversion emitted " + first.diagnostics().size()
                    + " diagnostics instead of " + expectedSize);
        }
        if (expectedSize == 0) {
            if (first.proof() != null) {
                throw new AssertionError("silent loaded conversion returned a proof");
            }
            return;
        }
        final Diagnostic diagnostic = first.diagnostics().all().getFirst();
        final String headline = diagnostic.message().toPlainString();
        if (headline.isBlank() || headline.indexOf('\n') >= 0 || headline.indexOf('\r') >= 0) {
            throw new AssertionError("conversion produced a blank or multiline headline");
        }
        if (diagnostic.code() == null || !declaredId(diagnostic.code().id())) {
            throw new AssertionError("conversion produced an undeclared source code");
        }
        if (input.operation() != 1 && first.proof() == null) {
            throw new AssertionError("error conversion returned no proof");
        }
    }

    /**
     * Consumes one bounded conversion scenario without allowing an early string read to exhaust the corpus.
     *
     * @param data the fuzz input provider
     * @return the fully consumed conversion scenario
     */
    @NotNull
    private static ConversionInput consumeInput(@NotNull final FuzzedDataProvider data) {
        final int operation = data.consumeInt(0, 5);
        final int variant = data.consumeInt(0, 5);
        final long number = data.consumeLong(-1, 1_000_000);
        final boolean flag = data.consumeBoolean();
        final int candidateCount = data.consumeInt(0, 8);
        final List<Integer> lengths = new ArrayList<>(candidateCount + 2);
        lengths.add(data.consumeInt(0, 256));
        lengths.add(data.consumeInt(0, 256));
        for (int index = 0; index < candidateCount; index++) {
            lengths.add(data.consumeInt(0, 64));
        }
        final String remaining = data.consumeRemainingAsString();
        final List<String> fields = new ArrayList<>(lengths.size());
        int offset = 0;
        for (final int length : lengths) {
            final int end = Math.min(offset + length, remaining.length());
            fields.add(remaining.substring(offset, end));
            offset = end;
        }
        return new ConversionInput(operation, variant, fields.getFirst(), fields.get(1), number, flag,
                List.copyOf(fields.subList(2, fields.size())));
    }

    /**
     * Runs one conversion in a fresh collector and captures expected success-variant misuse.
     *
     * @param input the fully consumed deterministic fuzz scenario
     * @return the finished conversion result
     */
    @NotNull
    private static ConversionResult convert(@NotNull final ConversionInput input) {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConversionAttempt attempt = attempt(input, diagnostics);
        final DiagnosticList result = diagnostics.finish();
        final List<String> rawMessages = result.all().stream()
                .map(diagnostic -> diagnostic.message().toRawString())
                .toList();
        return new ConversionResult(result, attempt.proof(), attempt.misuse(), rawMessages);
    }

    /**
     * Captures expected success-variant misuse around one dispatch.
     *
     * @param input the deterministic fuzz scenario
     * @param diagnostics the fresh collector receiving output
     * @return the proof-or-misuse result
     */
    @NotNull
    private static ConversionAttempt attempt(@NotNull final ConversionInput input,
                                             @NotNull final Diagnostics diagnostics) {
        try {
            return new ConversionAttempt(execute(input, diagnostics), false);
        } catch (final IllegalArgumentException failure) {
            if (!isSuccessVariant(input)) {
                throw failure;
            }
            return new ConversionAttempt(null, true);
        }
    }

    /**
     * Dispatches one deterministic scenario to its selected conversion entry point.
     *
     * @param input the deterministic fuzz scenario
     * @param diagnostics the fresh collector receiving output
     * @return an error proof, or {@code null} for an ordinary warning or silent load
     * @throws IllegalArgumentException if a success outcome is passed to a failure-only conversion
     */
    @Nullable
    private static ErrorReported execute(@NotNull final ConversionInput input,
                                         @NotNull final Diagnostics diagnostics) {
        return switch (input.operation()) {
            case 0 -> SourceReports.loadFailed(diagnostics, loadProblem(input), null);
            case 1 -> SourceReports.loaded(diagnostics, new LoadResult.Loaded(
                    SourceText.of(input.firstText(), input.secondText()),
                    StandardCharsets.UTF_8, input.flag()), null);
            case 2 -> SourceReports.limitExceeded(diagnostics, new SourceLimitException(
                    SourceLimit.values()[input.variant() % SourceLimit.values().length],
                    input.number(), input.number() + 1, null));
            case 3 -> SourceReports.lookupFailed(diagnostics, lookup(input), input.firstText(), null);
            case 4 -> SourceReports.listingFailed(
                    diagnostics, listing(input), ResourceId.parse("mem:/fuzz-directory"), null);
            case 5 -> SourceReports.environmentDenied(diagnostics,
                    new EnvironmentValue.Denied(input.secondText()), input.firstText(), null);
            default -> throw new AssertionError("unreachable conversion operation");
        };
    }

    /**
     * Builds a loading problem from bounded fuzz fields.
     *
     * @param input the deterministic fuzz scenario
     * @return a valid problem of any frozen loading kind
     */
    @NotNull
    private static LoadProblem loadProblem(@NotNull final ConversionInput input) {
        final LoadProblem.Kind kind = LoadProblem.Kind.values()[
                input.variant() % LoadProblem.Kind.values().length];
        return new LoadProblem(input.firstText(), kind, input.number(), input.secondText());
    }

    /**
     * Builds any frozen resource lookup outcome.
     *
     * @param input the deterministic fuzz scenario
     * @return a valid lookup outcome
     */
    @NotNull
    private static ResourceLookup lookup(@NotNull final ConversionInput input) {
        return switch (input.variant() % 4) {
            case 0 -> new ResourceLookup.Found(ResourceId.parse("mem:/found"));
            case 1 -> new ResourceLookup.NotFound(input.candidates());
            case 2 -> new ResourceLookup.Denied(input.secondText());
            case 3 -> new ResourceLookup.Invalid(input.secondText());
            default -> throw new AssertionError("unreachable lookup variant");
        };
    }

    /**
     * Builds any frozen directory-listing outcome.
     *
     * @param input the deterministic fuzz scenario
     * @return a valid listing outcome
     */
    @NotNull
    private static ListingResult listing(@NotNull final ConversionInput input) {
        return switch (input.variant() % 3) {
            case 0 -> new ListingResult.Listed(List.of());
            case 1 -> new ListingResult.Denied(input.secondText());
            case 2 -> new ListingResult.Failed(input.secondText());
            default -> throw new AssertionError("unreachable listing variant");
        };
    }

    /**
     * Reports whether the chosen operation deliberately passed a successful outcome to a failure converter.
     *
     * @param input the deterministic fuzz scenario
     * @return {@code true} for found lookups and listed directories
     */
    private static boolean isSuccessVariant(@NotNull final ConversionInput input) {
        return input.operation() == 3 && input.variant() % 4 == 0
                || input.operation() == 4 && input.variant() % 3 == 0;
    }

    /**
     * Checks membership in the fixed set declared by {@link SourceCodes}.
     *
     * @param id the emitted code id
     * @return whether one source code declares the id
     */
    private static boolean declaredId(@NotNull final String id) {
        for (final SourceCodes code : SourceCodes.values()) {
            if (code.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds fully consumed fuzz data so repeated conversions receive identical values.
     *
     * @param operation the conversion entry-point index
     * @param variant the outcome or enum variant index
     * @param firstText the source name, request or environment name
     * @param secondText the detail, reason or source text
     * @param number the bounded offset or source-limit value
     * @param flag whether a loaded value replaced malformed input
     * @param candidates immutable not-found candidates
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConversionInput(int operation, int variant, @NotNull String firstText,
                                   @NotNull String secondText, long number, boolean flag,
                                   @NotNull List<String> candidates) {
    }

    /**
     * Captures either the proof returned by dispatch or expected success-variant misuse.
     *
     * @param proof the returned proof, or {@code null} for a warning, silent load or misuse
     * @param misuse whether dispatch rejected a success variant
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConversionAttempt(@Nullable ErrorReported proof, boolean misuse) {
    }

    /**
     * Holds one conversion's proof, immutable diagnostics and raw deterministic messages.
     *
     * @param diagnostics finished immutable diagnostics
     * @param proof the emitted error proof, or {@code null} for warning or silent conversion
     * @param misuse whether a success variant was rejected as API misuse
     * @param rawMessages messages in deterministic emission order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConversionResult(@NotNull DiagnosticList diagnostics, @Nullable ErrorReported proof,
                                    boolean misuse, @NotNull List<String> rawMessages) {
    }
}
