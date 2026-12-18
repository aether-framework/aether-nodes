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

package de.splatgames.aether.nodes.ide;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.relex.RelexVerifier;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded analysis-host edit scripts and compares every token result with full tokenization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class HostEditFuzzTest {

    /**
     * Text fragments selected by the low nibble of each payload byte.
     */
    @NotNull
    private static final List<String> FRAGMENTS = List.of(
            "a", "bc", "+", " ", "\r\n", "\n", "😀", "!",
            "_", "09", "\t", "{}", "\"", "/*", "*/", "x");

    /**
     * Maximum workspace updates decoded from one fuzz input.
     */
    private static final int MAX_APPLIES = 32;

    /**
     * Maximum UTF-16 code units in any decoded overlay.
     */
    private static final int MAX_TEXT_LENGTH = 256;

    /**
     * Maximum payload bytes consumed for one replacement.
     */
    private static final int MAX_REPLACEMENT_FRAGMENTS = 64;

    @FuzzTest
    @DisplayName("host edits preserve exact incremental tokens and parsed text")
    void editsKeepTokensExact(@NotNull final byte[] data) {
        exercise(decode(data));
    }

    @Test
    @DisplayName("committed edit seeds replay without the Jazzer driver")
    void replaysCommittedSeeds() throws IOException {
        final Script insertion = decode(seed("insertion"));
        final Script crlf = decode(seed("crlf-split"));
        final Script inconsistent = decode(seed("inconsistent-replacements"));
        final Script removal = decode(seed("overlay-removal"));

        assertAll(
                () -> assertThat(insertion.steps()).singleElement().satisfies(step -> {
                    assertThat(step.text()).isEqualTo("a");
                    assertThat(step.applied()).containsExactly(
                            new TextReplacement(TextRange.empty(0), "a"));
                    assertThat(step.removeFirst()).isFalse();
                }),
                () -> assertThat(crlf.steps()).hasSize(2)
                        .extracting(Step::text)
                        .containsExactly("\r\n", "\ra\n"),
                () -> assertThat(inconsistent.steps()).singleElement().satisfies(step ->
                        assertThat(step.applied()).containsExactly(
                                new TextReplacement(TextRange.empty(1), "a"))),
                () -> assertThat(removal.steps()).hasSize(2).last().satisfies(step -> {
                    assertThat(step.removeFirst()).isTrue();
                    assertThat(step.text()).isEqualTo("bc");
                }));

        for (final Script script : List.of(insertion, crlf, inconsistent, removal)) {
            exercise(script);
        }
    }

    /**
     * Applies one decoded script and checks all host-level token and parse oracles after every update.
     *
     * @param script the bounded edit script
     */
    private static void exercise(@NotNull final Script script) {
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .syntax(HostTestLanguage.SYNTAX)
                .restartableLexer(
                        HostTestLanguage.LEXER,
                        HostTestLanguage.KINDS.vocabulary(),
                        HostTestLanguage.relexOptions())
                .build();
        final IncrementalRelexer relexer = Objects.requireNonNull(features.relexer());
        final VfsPath path = VfsPath.of("mem:///fuzz.tiny");
        try (AnalysisHost host = AnalysisHost.builder(features)
                .limits(IdeLimits.defaults().withRelexVerification(1))
                .build()) {
            for (final Step step : script.steps()) {
                final WorkspaceChange.Builder change = WorkspaceChange.builder();
                if (step.removeFirst()) {
                    change.removeOverlay(path);
                }
                change.setOverlay(path, step.text(), step.applied());
                host.apply(change.build());

                final Analysis analysis = host.snapshot();
                final FileId file = Objects.requireNonNull(analysis.fileId(path));
                final List<FileDiagnostic> diagnostics = analysis.diagnostics(file, Cancellation.NONE);
                final TokenBuffer tokens = analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE);
                final TokenBuffer full = relexer.tokenize(tokens.unit());
                final ParsedFile parsed = Objects.requireNonNull(analysis.parse(file, Cancellation.NONE));

                assertAll(
                        () -> assertThat(diagnostics)
                                .noneMatch(item -> item.diagnostic().code() == IdeCodes.RELEX_DIVERGED),
                        () -> assertThat(diagnostics)
                                .noneMatch(item -> item.diagnostic().code() == IdeCodes.PROVIDER_FAILED),
                        () -> assertThat(RelexVerifier.firstDifference(tokens, full)).isNull(),
                        () -> assertThat(parsed.text().asString()).isEqualTo(step.text()),
                        () -> assertThat(step.text().length()).isLessThanOrEqualTo(MAX_TEXT_LENGTH));
            }
        }
    }

    /**
     * Decodes a bounded sequence of complete overlay texts and possibly inconsistent edit metadata.
     *
     * <p>The first byte selects one through 32 updates. Each update then consumes flags, two scaled range endpoints,
     * a payload length and up to 64 fragment bytes. Flag bits zero and one select exact, absent, out-of-range or
     * wrong-result metadata; bit two inserts an overlay removal immediately before the set operation. Missing bytes are
     * zero. Replacement fragments are dropped once appending one would make the resulting text exceed 256 UTF-16 code
     * units.
     *
     * @param data raw fuzz bytes
     * @return a bounded deterministic edit script
     */
    @NotNull
    private static Script decode(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        final ByteBuffer input = ByteBuffer.wrap(data);
        final int count = 1 + (read(input) & (MAX_APPLIES - 1));
        final ArrayList<Step> steps = new ArrayList<>(count);
        String current = "";
        for (int index = 0; index < count; index++) {
            final int flags = read(input);
            final int start = scaledEndpoint(read(input), current.length() + 1);
            final int end = start + scaledEndpoint(read(input), current.length() - start + 1);
            final int payloadLength = Math.min(
                    read(input) & (MAX_REPLACEMENT_FRAGMENTS - 1), input.remaining());
            final int allowed = MAX_TEXT_LENGTH - (current.length() - (end - start));
            final StringBuilder replacement = new StringBuilder();
            for (int payload = 0; payload < payloadLength; payload++) {
                final String fragment = FRAGMENTS.get(read(input) & 15);
                if (replacement.length() + fragment.length() <= allowed) {
                    replacement.append(fragment);
                }
            }

            final TextReplacement exact = new TextReplacement(
                    TextRange.of(start, end), replacement.toString());
            final String text = exact.applyTo(current);
            final List<TextReplacement> applied = switch (flags & 3) {
                case 0 -> List.of(exact);
                case 1 -> List.of();
                case 2 -> List.of(new TextReplacement(
                        TextRange.empty(current.length() + 1), replacement.toString()));
                default -> List.of(new TextReplacement(exact.range(), "x" + exact.newText()));
            };
            steps.add(new Step(text, applied, (flags & 4) != 0));
            current = text;
        }
        return new Script(steps);
    }

    /**
     * Reads one unsigned byte, returning zero at the end of the input.
     *
     * @param input the bounded raw input cursor
     * @return the next unsigned byte or zero
     */
    private static int read(@NotNull final ByteBuffer input) {
        return input.hasRemaining() ? Byte.toUnsignedInt(input.get()) : 0;
    }

    /**
     * Scales one unsigned byte into {@code [0, bound)} without overflow.
     *
     * @param value unsigned byte value
     * @param bound positive exclusive bound
     * @return the selected endpoint component
     */
    private static int scaledEndpoint(final int value, final int bound) {
        return (value * bound) >>> 8;
    }

    /**
     * Loads one committed seed as ordinary test data without initializing Jazzer's driver implementation.
     *
     * @param name seed resource name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "HostEditFuzzTestInputs/editsKeepTokensExact/" + name;
        try (final InputStream input = Objects.requireNonNull(
                HostEditFuzzTest.class.getResourceAsStream(path), path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Stores one complete bounded edit script.
     *
     * @param steps non-empty immutable update sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Script(@NotNull List<Step> steps) {

        /**
         * Copies the decoded update sequence.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Script {
            steps = List.copyOf(Objects.requireNonNull(steps, "steps"));
        }
    }

    /**
     * Stores one final overlay update and its deliberately trusted or untrusted edit metadata.
     *
     * @param text complete final overlay text
     * @param applied replacement metadata passed to the host
     * @param removeFirst whether the same atomic update removes the old overlay first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Step(@NotNull String text, @NotNull List<TextReplacement> applied, boolean removeFirst) {

        /**
         * Copies and validates the decoded update values.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Step {
            Objects.requireNonNull(text, "text");
            applied = List.copyOf(Objects.requireNonNull(applied, "applied"));
        }
    }
}
