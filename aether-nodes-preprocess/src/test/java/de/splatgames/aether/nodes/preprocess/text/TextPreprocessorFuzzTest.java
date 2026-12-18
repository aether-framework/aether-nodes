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

package de.splatgames.aether.nodes.preprocess.text;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.include.IncludeMode;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.preprocess.include.TextualCyclePolicy;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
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
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes the complete text preprocessor under small finite limits and replays named structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextPreprocessorFuzzTest {

    /**
     * Directory containing named preprocessor seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/text/"
                    + "TextPreprocessorFuzzTestInputs/preprocessesBounded");

    /**
     * Small limits that bound arbitrary fuzz work.
     */
    @NotNull
    private static final PreprocessLimits LIMITS = PreprocessLimits.defaults()
            .withMaxSteps(2_000)
            .withMaxOutputChars(20_000)
            .withMaxOutputPerInvocation(2_000)
            .withMaxExpansionDepth(16)
            .withMaxIncludeDepth(8)
            .withMaxConditionalNesting(16);

    @FuzzTest
    @DisplayName("arbitrary four-file inputs terminate within limits and agree across provenance modes")
    void preprocessesBounded(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsAsciiString());
    }

    @Test
    @DisplayName("named seeds replay definitions includes conditionals bombs and escapes")
    void namedSeedsReachIntendedShapes() throws IOException {
        final FuzzRun defines = run(readSeed("defines"), ProvenanceDetail.FULL);
        final FuzzRun includes = run(readSeed("includes"), ProvenanceDetail.FULL);
        final FuzzRun conditionals = run(readSeed("conditionals"), ProvenanceDetail.FULL);
        final FuzzRun bomb = run(readSeed("bomb"), ProvenanceDetail.FULL);
        final FuzzRun escape = run(readSeed("escape"), ProvenanceDetail.FULL);

        assertAll(
                () -> assertThat(defines.result.macros().find("X")).isNotNull(),
                () -> assertThat(includes.result.report().includes())
                        .extracting(edge -> edge.kind()).contains(IncludeEdgeKind.ENTERED),
                () -> assertThat(conditionals.result.report().inactiveRanges()).isNotEmpty(),
                () -> assertThat(TextFixtures.codeIds(bomb.diagnostics)).endsWith("AN0480"),
                () -> assertThat(escape.result.text().asString()).contains("${X}"));
    }

    /**
     * Applies cross-mode, report, range, and copied-provenance invariants.
     *
     * @param input the arbitrary encoded multi-file input
     */
    private static void verify(@NotNull final String input) {
        final FuzzRun full = run(input, ProvenanceDetail.FULL);
        final FuzzRun flattened = run(input, ProvenanceDetail.FLATTENED);
        final FuzzRun none = run(input, ProvenanceDetail.NONE);

        assertAll(
                () -> assertThat(full.result.report().outputSize()).isEqualTo(full.result.text().length()),
                () -> assertThat(full.result.report().outputSize()).isLessThanOrEqualTo(20_000),
                () -> assertThat(full.result.report().steps()).isLessThanOrEqualTo(2_000),
                () -> assertThat(full.result.report().budgetExhausted()
                        && full.result.errorProof() == null).isFalse(),
                () -> assertThat(full.result.report().inactiveRanges())
                        .allMatch(range -> full.sources.findUnit(range.unit()) != null),
                () -> assertThat(flattened.result.text().asString()).isEqualTo(full.result.text().asString()),
                () -> assertThat(none.result.text().asString()).isEqualTo(full.result.text().asString()));
        assertCopiedCharacters(full);
    }

    /**
     * Verifies one-to-one file locations for characters whose complete provenance path is argument copies.
     *
     * @param run the full-provenance run
     */
    private static void assertCopiedCharacters(@NotNull final FuzzRun run) {
        final SourceUnit output = run.result.output();
        final String text = output.text().asString();
        for (int offset = 0; offset < text.length(); offset++) {
            final Span character = output.span(offset, offset + 1);
            if (allArgument(run.sources, character)) {
                final Span location = run.sources.fileLocation(character);
                assertThat(location.length()).isEqualTo(1);
                assertThat(run.sources.text(location)).isEqualTo(text.substring(offset, offset + 1));
            }
        }
    }

    /**
     * Walks one character's expansion segment chain and accepts only argument-copy edges.
     *
     * @param sources the run's source map
     * @param initial the output character
     * @return whether every expanded edge is an argument copy
     */
    private static boolean allArgument(@NotNull final SourceMap sources, @NotNull final Span initial) {
        Span current = initial;
        while (true) {
            final SourceUnit unit = Objects.requireNonNull(sources.findUnit(current.unit()), "unit");
            final SegmentMap segments = unit.segments();
            if (segments == null) {
                return true;
            }
            final int index = segments.indexAt(current.start());
            if (segments.role(index) != SegmentRole.ARGUMENT) {
                return false;
            }
            final Span origin = segments.origin(index);
            if (origin == null) {
                return false;
            }
            current = new Span(
                    origin.unit(),
                    origin.start() + current.start() - segments.start(index),
                    origin.start() + current.start() - segments.start(index) + 1);
        }
    }

    /**
     * Runs one encoded fuzz input in a selected provenance mode.
     *
     * @param input the root and up to three files separated by U+0001
     * @param detail the provenance mode
     * @return the source map, diagnostics, and result
     */
    @NotNull
    private static FuzzRun run(@NotNull final String input, @NotNull final ProvenanceDetail detail) {
        final String[] parts = input.split("\u0001", 4);
        final String rootText = parts.length == 0 ? "" : parts[0];
        final Map<String, String> files = new HashMap<>();
        for (int index = 1; index < parts.length; index++) {
            files.put("/f" + index + ".cfg", parts[index]);
        }
        final TextualCyclePolicy cyclePolicy = input.isEmpty() || (input.charAt(0) & 1) == 0
                ? TextualCyclePolicy.ERROR_ON_ACTIVE_STACK
                : TextualCyclePolicy.DEPTH_LIMITED;
        final IncludeOptions includes = new IncludeOptions(IncludeMode.TEXTUAL, cyclePolicy, true, false);
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .includes(includes)
                .limits(LIMITS)
                .detail(detail)
                .build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("f0.cfg", rootText), ResourceId.parse("mem:/f0.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(files));
        return new FuzzRun(sources, diagnostics, processor.run(request));
    }

    /**
     * Reads one named UTF-8 seed.
     *
     * @param name the seed file name
     * @return the exact seed text
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8);
    }

    /**
     * Holds one bounded fuzz run.
     *
     * @param sources the source map
     * @param diagnostics the open collector
     * @param result the preprocessing result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzRun(@NotNull SourceMap sources,
            @NotNull Diagnostics diagnostics,
            @NotNull TextPreprocessResult result) {
    }
}
