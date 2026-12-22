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

import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative behavior and finite work on deeply nested and expanding text inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextPreprocessorDeepTest {

    /**
     * Maximum wait for one bounded deep run on its explicitly small stack.
     */
    private static final long DEEP_THREAD_WAIT_SECONDS = 60L;

    /**
     * Maximum cleanup wait after interrupting a deep run that did not finish.
     */
    private static final long DEEP_THREAD_CLEANUP_SECONDS = 60L;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("ten thousand nested argument lists parse without stack overflow before paint suppresses re-entry")
    void handlesDeepArgumentsIteratively() throws InterruptedException {
        final String input = "@define f(a) ${a}\n"
                + "${f(".repeat(10_000) + "x" + ")}".repeat(10_000) + "\n";
        final AtomicReference<TextFixtures.Run> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = deepThread(() -> {
            try {
                result.set(TextFixtures.run(input));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        });

        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_WAIT_SECONDS));
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_CLEANUP_SECONDS));
        }

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(TextFixtures.codeIds(result.get().diagnostics())).isEmpty(),
                () -> assertThat(result.get().result().text().asString()).startsWith("\n${f(").endsWith(")}\n"));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("conditional overflow recovers after matching all physical closing directives")
    void recoversFromDeepConditionals() {
        final String input = "@if true\n".repeat(513) + "@endif\n".repeat(513) + "x\n";
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();

        final TextFixtures.Run run = TextFixtures.run(processor, input, Map.of());

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0424"),
                () -> assertThat(run.result().text().asString()).isEqualTo("x\n"));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("doubling expansions stop at the exact step limit in full and absent provenance modes")
    void boundsDoublingBomb() {
        final StringBuilder input = new StringBuilder("@define a0 x\n");
        for (int index = 1; index <= 26; index++) {
            input.append("@define a").append(index).append(" ${a").append(index - 1)
                    .append("}${a").append(index - 1).append("}\n");
        }
        input.append("${a26}\n");
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxSteps(100_000);
        final TextFixtures.Run full = runBomb(input.toString(), limits, ProvenanceDetail.FULL);
        final TextFixtures.Run none = runBomb(input.toString(), limits, ProvenanceDetail.NONE);

        assertAll(
                () -> assertThat(TextFixtures.codeIds(full.diagnostics())).containsExactly("AN0480"),
                () -> assertThat(full.result().report().steps()).isEqualTo(100_000),
                () -> assertThat(TextFixtures.codeIds(none.diagnostics())).containsExactly("AN0480"),
                () -> assertThat(none.result().report().steps()).isEqualTo(100_000),
                () -> assertThat(none.root().map().size()).isEqualTo(2));
    }

    @Test
    @Timeout(60)
    @DisplayName("line-bounded delimiter searches use linear cancellation work")
    void scansManyPlainLinesLinearly() {
        final String input = "abcdefgh\n".repeat(200_000) + "${X}\n";

        final CountedRun counted = countedRun(input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(1_800_005),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0448"),
                () -> assertThat(counted.polls()).as("cancellation polls for 200,001 lines")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("many literal candidates use linear cancellation work")
    void scansManyCandidatesOnOneLineLinearly() {
        final String input = "${1}".repeat(150_000) + '\n';

        final CountedRun counted = countedRun(input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(600_001),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(counted.polls()).as("cancellation polls for 150,000 literal candidates")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("unterminated argument invocations recover with linear cancellation work")
    void recoversManyUnterminatedInvocationsLinearly() {
        final String input = "${f(".repeat(20_000) + "}\n";

        final CountedRun counted = countedRun(input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(80_002),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .hasSize(20_000)
                        .containsOnly("AN0447"),
                () -> assertThat(counted.polls()).as("cancellation polls for 20,000 unterminated invocations")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("nested unterminated invocations recover with linear cancellation work")
    void recoversNestedUnterminatedInvocationsLinearly() {
        final int count = 20_000;
        final String input = "${f(".repeat(count) + ")}\n";

        final CountedRun counted = countedRun(input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(count * 4 + 3),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .hasSize(count)
                        .containsOnly("AN0447", "AN0448"),
                () -> assertThat(counted.polls()).as("cancellation polls for nested unterminated invocations")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("template construction caches nested unterminated openers with linear cancellation work")
    void buildsTemplateWithManyOpenersAndEscapeLinearly() {
        final int count = 20_000;
        final String input = "@define A " + "${f(".repeat(count) + "\n${A}\n";

        final CountedRun counted = countedRun(input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(count * 4 + 2),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsOnly("AN0447"),
                () -> assertThat(counted.polls()).as("cancellation polls for 20,000 nested candidate openers")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("opaque region recognition uses linear cancellation work")
    void scansManyOpaqueRegionsOnOneLineLinearly() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@")
                        .withOpaqueRegion("/*", "*/")
                        .withOpaqueRegion("<!--", "-->"))
                .build();
        final String input = "/**/".repeat(150_000) + '\n';

        final CountedRun counted = countedRun(processor, input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(600_001),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(counted.polls()).as("cancellation polls for 150,000 opaque regions")
                        .isLessThan(1_000L));
    }

    @Test
    @Timeout(60)
    @DisplayName("pending expansions slice from their matching piece with linear cancellation work")
    void rescansManyPendingPiecesWithoutRestartingAtFirstPiece() {
        final String input = "@define f(a) " + "${a}".repeat(30_000) + "\n${f(x${1})}\n";
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .detail(ProvenanceDetail.NONE)
                .build();

        final CountedRun counted = countedRun(processor, input);
        final TextFixtures.Run run = counted.run();

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(150_002),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(counted.polls()).as("cancellation polls for 30,000 pending pieces")
                        .isLessThan(1_000L));
    }

    /**
     * Runs the standard processor while counting cooperative cancellation polls.
     *
     * @param input generated fixture input
     * @return completed run and poll count
     */
    @NotNull
    private static CountedRun countedRun(@NotNull final String input) {
        return countedRun(TextFixtures.cfgBuilder().build(), input);
    }

    /**
     * Runs one processor while counting cooperative cancellation polls.
     *
     * @param processor configured processor
     * @param input generated fixture input
     * @return completed run and poll count
     */
    @NotNull
    private static CountedRun countedRun(@NotNull final TextPreprocessor processor,
            @NotNull final String input) {
        final AtomicLong polls = new AtomicLong();
        final TextFixtures.Run run = TextFixtures.run(processor, input, Map.of(), () -> {
            polls.incrementAndGet();
            return false;
        });
        return new CountedRun(run, polls.get());
    }

    /**
     * Creates the required small-stack platform thread for a deep-input probe.
     *
     * @param body the bounded test body
     * @return an unstarted platform thread with a 256 KiB stack request
     */
    @NotNull
    private static Thread deepThread(@NotNull final Runnable body) {
        final Thread thread = new Thread(null, body, "deep", 256 * 1_024);
        thread.setDaemon(true);
        return thread;
    }

    /**
     * Runs one doubling fixture at a selected provenance detail.
     *
     * @param input the generated definitions and invocation
     * @param limits the finite step limit
     * @param detail the provenance mode
     * @return the completed run
     */
    @NotNull
    private static TextFixtures.Run runBomb(@NotNull final String input,
            @NotNull final PreprocessLimits limits,
            @NotNull final ProvenanceDetail detail) {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(limits)
                .detail(detail)
                .build();
        return TextFixtures.run(processor, input, Map.of());
    }

    /**
     * Carries one completed run and its load-independent polling work.
     *
     * @param run completed preprocessing fixture
     * @param polls cancellation polls observed during the run
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CountedRun(@NotNull TextFixtures.Run run, long polls) {
    }
}
