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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;

import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded cooperative cancellation during sink callbacks and raw-trivia scans.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkCancellationTest {

    @Test
    @DisplayName("publishes the documented cancellation interval")
    void publishesInterval() {
        assertThat(GreenTreeSink.CANCELLATION_INTERVAL).isEqualTo(65_536);
    }

    @Test
    @DisplayName("cancels inside one token event with more than one interval of trivia pieces")
    void cancelsInsideOneTokenEvent() {
        final TokenBuffer tokens = manyTrivia(GreenTreeSink.CANCELLATION_INTERVAL + 16);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).cancellation(() -> true).build();
        sink.startNode(kind(TestKind.ROOT));

        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 0, 1))
                .isInstanceOf(CancelledException.class);
        assertThatThrownBy(sink::finish)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("green tree sink already finished");
    }

    @Test
    @DisplayName("cancels while the reusable run reads a trivia interval a second time")
    void cancelsWhileFillingTriviaRun() {
        final TokenBuffer tokens = manyTrivia(GreenTreeSink.CANCELLATION_INTERVAL + 16);
        final int[] polls = new int[1];
        final Cancellation cancellation = () -> ++polls[0] >= 2;
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).cancellation(cancellation).build();
        sink.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 0, 1))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls[0]).isEqualTo(2));
    }

    @Test
    @DisplayName("the default no-cancellation source completes a large trivia scan")
    void defaultNeverCancels() {
        final TokenBuffer tokens = manyTrivia(GreenTreeSink.CANCELLATION_INTERVAL + 16);

        assertThatCode(() -> SinkFixtures.direct(tokens, de.splatgames.aether.nodes.syntax.TriviaPolicy.sameLine()))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a cancellation source that requests at its second poll aborts later in the scan")
    void cancelsAfterSeveralPolls() {
        final TokenBuffer tokens = manyTrivia(2 * GreenTreeSink.CANCELLATION_INTERVAL + 32);
        final int[] polls = new int[1];
        final Cancellation cancellation = () -> ++polls[0] >= 2;
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).cancellation(cancellation).build();
        sink.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 0, 1))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(polls[0]).isEqualTo(2));
    }

    /**
     * Builds one raw whitespace token per source space between two significant tokens.
     *
     * @param count the positive trivia-piece count
     * @return a validated whole-file token buffer
     */
    @NotNull
    private static TokenBuffer manyTrivia(final int count) {
        final String text = "a" + " ".repeat(count) + "b";
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("cancellation.test", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, SinkFixtures.tokens("").vocabulary());
        builder.add(kind(TestKind.IDENT), 0, 0);
        for (int index = 0; index < count; index++) {
            builder.add(kind(TestKind.WHITESPACE), index + 1, 0);
        }
        builder.add(kind(TestKind.IDENT), count + 1, 0);
        return builder.build(text.length());
    }
}
