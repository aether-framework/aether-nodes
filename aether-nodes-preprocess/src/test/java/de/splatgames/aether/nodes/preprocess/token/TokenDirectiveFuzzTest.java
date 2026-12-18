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

package de.splatgames.aether.nodes.preprocess.token;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.DirectiveOccurrence;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded token-directive documents and replays named interaction seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveFuzzTest {

    /**
     * Small finite limits for arbitrary directive documents.
     */
    @NotNull
    private static final PreprocessLimits LIMITS = PreprocessLimits.defaults()
            .withMaxSteps(500)
            .withMaxOutputTokens(2_000)
            .withMaxOutputPerInvocation(100)
            .withMaxExpansionDepth(16)
            .withMaxIncludeDepth(8)
            .withMaxConditionalNesting(16);

    /**
     * Three deterministic include resources available to generated roots.
     */
    @NotNull
    private static final Map<String, String> FILES = Map.of(
            "/guard.h", "#ifndef GUARD_H\n#define GUARD_H\n#include \"guard.h\"\nguard\n#endif",
            "/once.h", "#pragma once\n#define ONCE_VALUE 2\nONCE_VALUE",
            "/self.h", "#include \"self.h\"\nself");

    /**
     * Small expressions selected by generated conditional directives.
     */
    private static final String @NotNull [] EXPRESSIONS = {
        "0", "1", "defined A", "defined(A)", "A", "1 + 2 == 3", "0 && 1 / 0", "1 ? 1 : 0"
    };

    /**
     * Directory containing named directive-document seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/token/"
                    + "TokenDirectiveFuzzTestInputs/processesDirectiveDocumentsBounded");

    @FuzzTest
    @DisplayName("generated directive documents terminate and agree across provenance modes")
    void processesDirectiveDocumentsBounded(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("named seeds replay guarded includes arguments nesting remaps and malformed directives")
    void namedSeedsReachIntendedShapes() throws IOException {
        final byte[] guardedBytes = readSeed("guarded-self-include");
        final byte[] argumentBytes = readSeed("args-with-directives");
        final byte[] deepBytes = readSeed("deep-conditionals");
        final byte[] remapBytes = readSeed("line-remaps");
        final byte[] garbageBytes = readSeed("garbage-directives");
        replay(guardedBytes);
        replay(argumentBytes);
        replay(deepBytes);
        replay(remapBytes);
        replay(garbageBytes);

        final FuzzRun guarded = runLiteral(guardedBytes);
        final FuzzRun arguments = runLiteral(argumentBytes);
        final FuzzRun deep = runLiteral(deepBytes);
        final FuzzRun remaps = runLiteral(remapBytes);
        final FuzzRun garbage = runLiteral(garbageBytes);
        assertAll(
                () -> assertThat(guarded.output().report().includes())
                        .extracting(IncludeEdge::kind).contains(IncludeEdgeKind.SKIPPED_GUARDED),
                () -> assertThat(MiniCpp.spellings(arguments.output())).isEqualTo("[ 7 ]"),
                () -> assertThat(deep.output().report().inactiveRanges()).isNotEmpty(),
                () -> assertThat(remaps.sources().lineRemaps(remaps.root().id())).isNotEmpty(),
                () -> assertThat(garbage.diagnostics().snapshot().all()).isNotEmpty());
    }

    /**
     * Generates a document and verifies mode parity, determinism, limits, reports, and provenance.
     *
     * @param bytes complete fuzz input
     */
    private static void verify(@NotNull final byte @NotNull [] bytes) {
        final GeneratedProgram generated = generate(bytes);
        final Program program = generated.program();
        final ProvenanceDetail selectedDetail = generated.detail();
        final FuzzRun selected = run(program, selectedDetail);
        final FuzzRun full = selectedDetail == ProvenanceDetail.FULL
                ? selected : run(program, ProvenanceDetail.FULL);
        final FuzzRun flattened = selectedDetail == ProvenanceDetail.FLATTENED
                ? selected : run(program, ProvenanceDetail.FLATTENED);
        final FuzzRun none = selectedDetail == ProvenanceDetail.NONE
                ? selected : run(program, ProvenanceDetail.NONE);
        final FuzzRun repeated = run(program, ProvenanceDetail.FULL);

        assertReport(full);
        assertReport(flattened);
        assertReport(none);
        assertFullSpellings(full);
        assertAll(
                () -> assertThat(texts(flattened.output())).isEqualTo(texts(full.output())),
                () -> assertThat(texts(none.output())).isEqualTo(texts(full.output())),
                () -> assertThat(kinds(flattened.output())).isEqualTo(kinds(full.output())),
                () -> assertThat(kinds(none.output())).isEqualTo(kinds(full.output())),
                () -> assertThat(codes(flattened.diagnostics())).isEqualTo(codes(full.diagnostics())),
                () -> assertThat(codes(none.diagnostics())).isEqualTo(codes(full.diagnostics())),
                () -> assertThat(texts(repeated.output())).isEqualTo(texts(full.output())),
                () -> assertThat(kinds(repeated.output())).isEqualTo(kinds(full.output())),
                () -> assertThat(codes(repeated.diagnostics())).isEqualTo(codes(full.diagnostics())),
                () -> assertThat(repeated.output().report()).isEqualTo(full.output().report()));
    }

    /**
     * Replays one seed through the production byte adapter and verifies its selected-mode report.
     *
     * @param bytes complete seed bytes
     */
    private static void replay(@NotNull final byte @NotNull [] bytes) {
        final GeneratedProgram generated = generate(bytes);
        assertReport(run(generated.program(), generated.detail()));
    }

    /**
     * Decodes source and policy choices from one byte sequence.
     *
     * @param bytes complete fuzz input
     * @return generated program and selected detail
     */
    @NotNull
    private static GeneratedProgram generate(@NotNull final byte @NotNull [] bytes) {
        final FuzzInput input = new FuzzInput(bytes);
        final String source = document(input);
        final OverflowAction overflow = switch (input.nextInt(0, 1)) {
            case 0 -> OverflowAction.ABORT;
            default -> OverflowAction.CONTINUE;
        };
        final ArgumentDirectivePolicy arguments = switch (input.nextInt(0, 1)) {
            case 0 -> ArgumentDirectivePolicy.PROCESS;
            default -> ArgumentDirectivePolicy.REJECT;
        };
        final ProvenanceDetail detail = switch (input.nextInt(0, 2)) {
            case 0 -> ProvenanceDetail.FULL;
            case 1 -> ProvenanceDetail.FLATTENED;
            default -> ProvenanceDetail.NONE;
        };
        return new GeneratedProgram(new Program(source, overflow, arguments), detail);
    }

    /**
     * Generates up to forty directive or ordinary logical lines.
     *
     * @param input deterministic byte adapter
     * @return complete generated source
     */
    @NotNull
    private static String document(@NotNull final FuzzInput input) {
        final int lineCount = input.nextInt(0, 40);
        final StringBuilder result = new StringBuilder(lineCount * 18);
        for (int index = 0; index < lineCount; index++) {
            if (index > 0) {
                result.append('\n');
            }
            appendLine(result, input, index);
        }
        return result.toString();
    }

    /**
     * Appends one selected directive template or ordinary line.
     *
     * @param result document destination
     * @param input deterministic byte adapter
     * @param index zero-based line index
     */
    private static void appendLine(@NotNull final StringBuilder result,
            @NotNull final FuzzInput input,
            final int index) {
        switch (input.nextInt(0, 23)) {
            case 0 -> result.append("#define A ").append(input.nextInt(0, 3));
            case 1 -> result.append("#define F(x) [x]");
            case 2 -> result.append("#define V(...) __VA_ARGS__");
            case 3 -> result.append("#define R R R");
            case 4 -> result.append("#undef A");
            case 5 -> result.append("#if ").append(expression(input));
            case 6 -> result.append("#elif ").append(expression(input));
            case 7 -> result.append("#else");
            case 8 -> result.append("#endif");
            case 9 -> result.append("#ifdef A");
            case 10 -> result.append("#ifndef A");
            case 11 -> result.append("#include \"guard.h\"");
            case 12 -> result.append("#include <once.h>");
            case 13 -> result.append("#include \"self.h\"");
            case 14 -> result.append("#line ").append(input.nextInt(1, 500));
            case 15 -> result.append("#line ").append(input.nextInt(1, 500)).append(" \"virtual.c\"");
            case 16 -> result.append("#pragma once");
            case 17 -> result.append("#error fuzz ").append(index);
            case 18 -> result.append("#warning fuzz ").append(index);
            case 19 -> result.append('#');
            case 20 -> result.append("#garbage ").append(index);
            case 21 -> result.append("F(");
            case 22 -> result.append(')');
            default -> result.append("A F(1) V(A, 2) __LINE__");
        }
    }

    /**
     * Selects one small expression.
     *
     * @param input deterministic byte adapter
     * @return expression spelling
     */
    @NotNull
    private static String expression(@NotNull final FuzzInput input) {
        return EXPRESSIONS[input.nextInt(0, EXPRESSIONS.length - 1)];
    }

    /**
     * Runs one generated program in one provenance mode.
     *
     * @param program source and policy choices
     * @param detail provenance detail
     * @return completed run
     */
    @NotNull
    private static FuzzRun run(@NotNull final Program program, @NotNull final ProvenanceDetail detail) {
        final TokenPreprocessor engine = MiniCpp.directiveBuilder()
                .limits(LIMITS)
                .overflow(program.overflow())
                .directivesInArguments(program.arguments())
                .detail(detail)
                .build();
        return run(engine, program.source());
    }

    /**
     * Runs one named literal document under the default fuzz policies.
     *
     * @param bytes UTF-8 document bytes
     * @return completed full-detail run
     */
    @NotNull
    private static FuzzRun runLiteral(@NotNull final byte @NotNull [] bytes) {
        final Program program = new Program(
                new String(bytes, StandardCharsets.UTF_8),
                OverflowAction.CONTINUE,
                ArgumentDirectivePolicy.PROCESS);
        return run(program, ProvenanceDetail.FULL);
    }

    /**
     * Runs one configured immutable engine over a fresh source-map lineage.
     *
     * @param engine configured engine
     * @param source root source text
     * @return source map, root, diagnostics, and output
     */
    @NotNull
    private static FuzzRun run(@NotNull final TokenPreprocessor engine, @NotNull final String source) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("fuzz.c", source), ResourceId.parse("mem:/fuzz.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(FILES));
        return new FuzzRun(sources, root, diagnostics, engine.run(request));
    }

    /**
     * Verifies finite report values and structural span invariants.
     *
     * @param run completed run
     */
    private static void assertReport(@NotNull final FuzzRun run) {
        final ExpandedTokens output = run.output();
        assertAll(
                () -> assertThat(output.size()).isPositive(),
                () -> assertThat(output.kind(output.size() - 1).isEof()).isTrue(),
                () -> assertThat(output.report().steps()).isLessThanOrEqualTo(LIMITS.maxSteps()),
                () -> assertThat(output.report().outputSize()).isLessThanOrEqualTo(LIMITS.maxOutputTokens()),
                () -> assertThat(output.report().budgetExhausted()
                        && output.report().errorProof() == null).isFalse());

        Span previous = null;
        for (final Span range : output.report().inactiveRanges()) {
            assertLive(run.sources(), range);
            if (previous != null) {
                assertThat(compare(previous, range)).isLessThanOrEqualTo(0);
                if (previous.unit().equals(range.unit())) {
                    assertThat(previous.end()).isLessThanOrEqualTo(range.start());
                }
            }
            previous = range;
        }
        for (final DirectiveOccurrence occurrence : output.report().directives()) {
            assertLive(run.sources(), occurrence.line());
            assertLive(run.sources(), occurrence.nameSpan());
            assertThat(occurrence.line().contains(occurrence.nameSpan())).isTrue();
        }
        for (final IncludeEdge edge : output.report().includes()) {
            assertLive(run.sources(), edge.directive());
            switch (edge.kind()) {
                case ENTERED, CACHED -> assertAll(
                        () -> assertThat(edge.target()).isNotNull(),
                        () -> assertThat(edge.unit()).isNotNull());
                case SKIPPED_GUARDED, SKIPPED_ONCE -> assertAll(
                        () -> assertThat(edge.target()).isNotNull(),
                        () -> assertThat(edge.unit()).isNull());
                case FAILED -> assertThat(edge.unit()).isNull();
            }
        }
    }

    /**
     * Verifies authoritative full-detail spellings and live public locations.
     *
     * @param run full-detail run
     */
    private static void assertFullSpellings(@NotNull final FuzzRun run) {
        for (int index = 0; index < run.output().size() - 1; index++) {
            final Span location = run.output().location(index);
            assertLive(run.sources(), location);
            if (!run.output().kind(index).isError()) {
                final Span spelling = run.sources().spelling(location);
                assertThat(run.sources().text(spelling)).isEqualTo(run.output().text(index));
            }
        }
    }

    /**
     * Verifies that one span belongs to a live unit and stays within its text.
     *
     * @param sources source-map lineage
     * @param span checked span
     */
    private static void assertLive(@NotNull final SourceMap sources, @NotNull final Span span) {
        final SourceUnit unit = sources.findUnit(span.unit());
        assertThat(unit).isNotNull();
        assertThat(span.start()).isGreaterThanOrEqualTo(0);
        assertThat(span.end()).isBetween(span.start(), unit == null ? span.end() : unit.text().length());
    }

    /**
     * Compares spans by unit index, start, and end.
     *
     * @param left first span
     * @param right second span
     * @return conventional comparison result
     */
    private static int compare(@NotNull final Span left, @NotNull final Span right) {
        int result = Integer.compare(left.unit().index(), right.unit().index());
        if (result == 0) {
            result = Integer.compare(left.start(), right.start());
        }
        return result == 0 ? Integer.compare(left.end(), right.end()) : result;
    }

    /**
     * Collects output token texts including EOF.
     *
     * @param output expanded output
     * @return immutable text list
     */
    @NotNull
    private static List<String> texts(@NotNull final ExpandedTokens output) {
        final ArrayList<String> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.text(index));
        }
        return List.copyOf(result);
    }

    /**
     * Collects output kind ids including EOF.
     *
     * @param output expanded output
     * @return immutable kind-id list
     */
    @NotNull
    private static List<Integer> kinds(@NotNull final ExpandedTokens output) {
        final ArrayList<Integer> result = new ArrayList<>(output.size());
        for (int index = 0; index < output.size(); index++) {
            result.add(output.kindId(index));
        }
        return List.copyOf(result);
    }

    /**
     * Collects diagnostic code ids in emission order.
     *
     * @param diagnostics source collector
     * @return immutable code-id list
     */
    @NotNull
    private static List<String> codes(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }

    /**
     * Reads one named binary seed.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the seed cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        return Files.readAllBytes(SEED_DIRECTORY.resolve(name));
    }

    /**
     * Couples byte-generated program choices with the selected provenance detail.
     *
     * @param program generated program
     * @param detail selected detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GeneratedProgram(@NotNull Program program, @NotNull ProvenanceDetail detail) {
    }

    /**
     * Stores one generated document and its run policies.
     *
     * @param source generated root source
     * @param overflow selected overflow action
     * @param arguments selected argument-directive policy
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull String source,
            @NotNull OverflowAction overflow,
            @NotNull ArgumentDirectivePolicy arguments) {
    }

    /**
     * Stores one complete fuzz run.
     *
     * @param sources source-map lineage
     * @param root root unit
     * @param diagnostics request diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzRun(@NotNull SourceMap sources,
            @NotNull SourceUnit root,
            @NotNull Diagnostics diagnostics,
            @NotNull ExpandedTokens output) {
    }

    /**
     * Consumes unsigned bytes from the front and supplies deterministic bounded choices after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FuzzInput {

        /**
         * Immutable fuzz bytes.
         */
        private @NotNull final byte @NotNull [] bytes;

        /**
         * Next unread byte index.
         */
        private int index;

        /**
         * Copies one fuzz input.
         *
         * @param bytes source bytes
         */
        private FuzzInput(@NotNull final byte @NotNull [] bytes) {
            this.bytes = bytes.clone();
        }

        /**
         * Consumes one integer in an inclusive range.
         *
         * @param minimum inclusive minimum
         * @param maximum inclusive maximum
         * @return bounded choice
         */
        private int nextInt(final int minimum, final int maximum) {
            if (minimum > maximum) {
                throw new IllegalArgumentException("minimum exceeds maximum");
            }
            return minimum + this.nextByte() % (maximum - minimum + 1);
        }

        /**
         * Consumes one unsigned byte or returns zero after exhaustion.
         *
         * @return value from zero through 255
         */
        private int nextByte() {
            if (this.index >= this.bytes.length) {
                return 0;
            }
            return this.bytes[this.index++] & 0xff;
        }
    }
}
