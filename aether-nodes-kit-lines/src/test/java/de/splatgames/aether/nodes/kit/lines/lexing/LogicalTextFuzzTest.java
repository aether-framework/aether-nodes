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

package de.splatgames.aether.nodes.kit.lines.lexing;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.kit.lines.OffsetMap;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fuzzes logical text assembly, registration and bidirectional mappings over bounded arbitrary physical text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogicalTextFuzzTest {

    /**
     * Maximum number of decoded alphabet atoms in one regression input.
     */
    private static final int MAX_ATOMS = 256;

    /**
     * Text atoms selected by each byte after the strategy selector.
     */
    private static final String[] ALPHABET = {
            "a", " ", "\t", "\\", "#", ";", "=", "[", "]", "\"", "\r", "\n", "😀"
    };

    /**
     * Comment syntax shared by immutable strategy fixtures.
     */
    private static final CommentSyntax COMMENTS = CommentSyntax.lineComments("#", ";");

    /**
     * The reader fuzz target's seven strategy configurations, in the same selector order.
     */
    private static final Continuation[] STRATEGIES = {
            Continuation.none(),
            Continuation.backslash(),
            BackslashContinuation.builder()
                    .joiner(" ")
                    .backslashRun(BackslashContinuation.Run.ODD)
                    .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                    .skipCommentLines(COMMENTS)
                    .stripLeadingWhitespace(true)
                    .build(),
            BackslashContinuation.builder()
                    .skipCommentLines(COMMENTS)
                    .markerOnCommentLines(false)
                    .build(),
            Continuation.indentation(),
            IndentationContinuation.builder()
                    .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                    .commentLines(COMMENTS, IndentationContinuation.CommentLines.SKIP)
                    .build(),
            IndentationContinuation.builder()
                    .commentLines(COMMENTS, IndentationContinuation.CommentLines.CONTENT)
                    .stripPieces(false)
                    .build()
    };

    /**
     * Classpath directory containing committed replay seeds.
     */
    private static final String SEED_RESOURCE_DIRECTORY = "LogicalTextFuzzTestInputs/buildsArbitraryText/";

    @FuzzTest
    @DisplayName("assembles and registers arbitrary line text without violating mapping invariants")
    void buildsArbitraryText(@NotNull final byte[] data) {
        verify(decode(data));
    }

    @Test
    @DisplayName("committed fuzz seeds reach their intended continuation shapes")
    void seedRecipesReachExpectedShapes() {
        final LogicalText empty = build(readSeed("empty"));
        final LogicalText joined = build(readSeed("backslash-join"));
        final LogicalText dangling = build(readSeed("dangling"));
        final LogicalText crlf = build(readSeed("crlf-join"));
        final LogicalText indentation = build(readSeed("indentation-rollback"));
        final LogicalText systemd = build(readSeed("systemd-skip"));

        assertThat(empty.text()).isEmpty();
        assertThat(joined.text()).isEqualTo("aa");
        assertThat(joined.hasJoins()).isTrue();
        assertThat(dangling.text()).isEqualTo("a");
        assertThat(dangling.hasJoins()).isFalse();
        assertThat(crlf.text()).isEqualTo("aa");
        assertThat(indentation.text()).isEqualTo("a\n\na");
        assertThat(indentation.lineCount()).isEqualTo(3);
        assertThat(indentation.hasJoins()).isFalse();
        assertThat(systemd.text()).isEqualTo("a a\n");
        assertThat(systemd.lineCount()).isOne();
        assertThat(systemd.hasJoins()).isTrue();
    }

    /**
     * Checks all independent reader, map and registration invariants for one decoded input.
     *
     * @param input the decoded strategy and physical text
     */
    private static void verify(@NotNull final Input input) {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("fuzz.lines", input.text()));
        final LogicalText logical = LogicalText.of(physical, input.strategy(), LineLimits.defaults(),
                Diagnostics.create());
        final String physicalText = physical.text().asString();
        final OffsetMap offsets = logical.offsets();

        for (int segment = 0; segment < offsets.segmentCount(); segment++) {
            final int logicalStart = offsets.segmentLogicalStart(segment);
            final int sourceStart = offsets.segmentSourceStart(segment);
            final int length = offsets.segmentLength(segment);
            final String logicalPiece = logical.text().substring(logicalStart, logicalStart + length);
            if (offsets.isInserted(segment)) {
                if (length > 0 && !logicalPiece.equals(input.strategy().joiner())) {
                    fail("inserted segment differs from the continuation joiner");
                }
            } else {
                final String physicalPiece = physicalText.substring(sourceStart, sourceStart + length);
                if (!logicalPiece.equals(physicalPiece)) {
                    fail("copied segment differs from physical source");
                }
            }
        }

        final LogicalLineReader reader = LogicalLineReader.open(physical, input.strategy(), LineLimits.defaults(),
                Diagnostics.create());
        final LineMap lines = physical.text().lines();
        int lineIndex = 0;
        LogicalLine line = reader.next();
        while (line != null) {
            if (lineIndex >= logical.lineCount()) {
                fail("logical text emitted fewer lines than its reader");
            }
            final int terminatorStart = lines.lineContentEnd(line.lastPhysicalLine());
            final String expected = line.text() + physicalText.substring(terminatorStart, line.consumedEnd());
            final int logicalStart = logical.lineStart(lineIndex);
            if (!logical.text().startsWith(expected, logicalStart)) {
                fail("logical line and terminator do not occur at the retained line start");
            }
            lineIndex++;
            line = reader.next();
        }
        if (lineIndex != logical.lineCount()) {
            fail("logical line count differs from the reader count");
        }
        if (logical.isIdentity() != logical.text().equals(physicalText)) {
            fail("identity flag differs from character equality");
        }

        final SourceUnit registered = logical.register();
        if (logical.isIdentity() != (registered == physical)) {
            fail("registration identity differs from text identity");
        }
        if (!registered.text().asString().equals(logical.text())) {
            fail("registered text differs from logical text");
        }
        for (int segment = 0; segment < offsets.segmentCount(); segment++) {
            if (offsets.isInserted(segment)) {
                continue;
            }
            final int start = offsets.segmentLogicalStart(segment);
            final int end = start + offsets.segmentLength(segment);
            for (int logicalOffset = start; logicalOffset < end; logicalOffset++) {
                final int sourceOffset = logical.toSourceOffset(logicalOffset);
                final Span location = map.fileLocation(registered.span(logicalOffset, logicalOffset));
                if (!location.equals(Span.empty(physical.id(), sourceOffset))) {
                    fail("registered copied position resolves to another physical location");
                }
                if (logical.toLogicalOffset(sourceOffset) != logicalOffset) {
                    fail("copied position does not round-trip through the inverse map");
                }
            }
        }
    }

    /**
     * Reads one committed Jazzer replay seed from the matching classpath resource.
     *
     * @param name the seed file name below {@link #SEED_RESOURCE_DIRECTORY}
     * @return the exact committed seed bytes
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws AssertionError if the resource is absent or cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) {
        final String path = SEED_RESOURCE_DIRECTORY + Objects.requireNonNull(name, "name");
        final InputStream resource = LogicalTextFuzzTest.class.getResourceAsStream(path);
        if (resource == null) {
            throw new AssertionError("missing fuzz seed: " + path);
        }
        try (resource) {
            return resource.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed: " + path, exception);
        }
    }

    /**
     * Builds a logical text for a named seed assertion.
     *
     * @param data the encoded seed bytes
     * @return the assembled logical text
     */
    @NotNull
    private static LogicalText build(@NotNull final byte[] data) {
        final Input input = decode(data);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("seed.lines", input.text()));
        return LogicalText.of(unit, input.strategy(), LineLimits.defaults(), Diagnostics.create());
    }

    /**
     * Decodes a bounded byte array into one of seven strategies and a physical source string.
     *
     * @param data the fuzzer bytes
     * @return the decoded input
     */
    @NotNull
    private static Input decode(@NotNull final byte[] data) {
        final int selector = data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]) % STRATEGIES.length;
        final Continuation strategy = STRATEGIES[selector];
        final StringBuilder text = new StringBuilder(Math.min(MAX_ATOMS, Math.max(0, data.length - 1)));
        final int end = Math.min(data.length, MAX_ATOMS + 1);
        for (int index = 1; index < end; index++) {
            text.append(ALPHABET[Byte.toUnsignedInt(data[index]) % ALPHABET.length]);
        }
        return new Input(strategy, text.toString());
    }

    /**
     * Couples a decoded continuation policy with its physical text.
     *
     * @param strategy the continuation policy
     * @param text the bounded physical text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Input(@NotNull Continuation strategy, @NotNull String text) {
    }
}
