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

import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;

import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every event-ordering and builder misuse failure of the green-tree sink.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkContractTest {

    @Test
    @DisplayName("rejects finishNode and finish before a root is complete")
    void rejectsPrematureCompletion() {
        final GreenTreeSink unopened = sink("");
        final GreenTreeSink open = sink("");
        open.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatThrownBy(unopened::finishNode)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("finishNode without an open node"),
                () -> assertThatThrownBy(unopened::finish)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the tree root was not finished"),
                () -> assertThatThrownBy(open::finishNode)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the root node was closed without an end-of-file token event"));
    }

    @Test
    @DisplayName("rejects token callbacks outside a node")
    void rejectsTokenOutsideNode() {
        final GreenTreeSink sink = sink("a");

        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 0, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("token outside any node; call startNode first");
    }

    @Test
    @DisplayName("rejects a second root and every construction callback after finish")
    void rejectsSecondRootAndUseAfterFinish() {
        final TokenBuffer tokens = SinkFixtures.tokens("");
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.EOF), 0, 1);
        sink.finishNode();

        assertThatThrownBy(() -> sink.startNode(kind(TestKind.ROOT)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the tree root is already closed");
        sink.finish();

        assertAll(
                () -> assertThatThrownBy(() -> sink.startNode(kind(TestKind.ROOT)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("green tree sink already finished"),
                () -> assertThatThrownBy(() -> sink.token(kind(TestKind.EOF), 0, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("green tree sink already finished"),
                () -> assertThatThrownBy(sink::finishNode)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("green tree sink already finished"),
                () -> assertThatThrownBy(sink::finish)
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("green tree sink already finished"));
    }

    @Test
    @DisplayName("rejects nodes and tokens after EOF before the root closes")
    void rejectsCallbacksAfterEof() {
        final TokenBuffer tokens = SinkFixtures.tokens("");
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.EOF), 0, 1);

        assertAll(
                () -> assertThatThrownBy(() -> sink.startNode(kind(TestKind.ENTRY)))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no node may start after the end-of-file token"),
                () -> assertThatThrownBy(() -> sink.token(kind(TestKind.EOF), 0, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("no token may follow the end-of-file token"));
    }

    @Test
    @DisplayName("rejects a token event that moves behind the next raw index")
    void rejectsBackwardRawIndex() {
        final GreenTreeSink sink = sink("a b");
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.IDENT), 0, 1);

        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 1, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("token at raw index 1 precedes the next unconsumed raw index 2");
    }

    @Test
    @DisplayName("reports a skipped significant token at the following event and at EOF")
    void rejectsSkippedSignificantToken() {
        final GreenTreeSink nextToken = sink("a+b");
        nextToken.startNode(kind(TestKind.ROOT));
        nextToken.token(kind(TestKind.IDENT), 0, 1);
        final GreenTreeSink atEof = sink("a+b");
        atEof.startNode(kind(TestKind.ROOT));
        atEof.token(kind(TestKind.IDENT), 0, 1);

        assertAll(
                () -> assertThatThrownBy(() -> nextToken.token(kind(TestKind.IDENT), 2, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("raw token 1 (PLUS) was never delivered to the sink"),
                () -> assertThatThrownBy(() -> atEof.token(kind(TestKind.EOF), 3, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("raw token 1 (PLUS) was never delivered to the sink"));
    }

    @Test
    @DisplayName("rejects a normal token range that reaches EOF")
    void rejectsRangeReachingEof() {
        final TokenBuffer tokens = SinkFixtures.buffer(
                "ab", List.of(kind(TestKind.IDENT), kind(TestKind.IDENT)), 0, 1);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));

        assertThatThrownBy(() -> sink.token(kind(TestKind.SHR), 1, 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("token range [1, 3) reaches the end-of-file token at 2");
    }

    @Test
    @DisplayName("rejects counts outside one through eight")
    void rejectsInvalidCounts() {
        final GreenTreeSink zero = sink("a");
        zero.startNode(kind(TestKind.ROOT));
        final GreenTreeSink nine = sink("a");
        nine.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> zero.token(kind(TestKind.IDENT), 0, 0))
                        .withMessage("token count must be from 1 through 8, found 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> nine.token(kind(TestKind.IDENT), 0, 9))
                        .withMessage("token count must be from 1 through 8, found 9"));
    }

    @Test
    @DisplayName("rejects negative and past-end raw token indices")
    void rejectsInvalidRawIndices() {
        final GreenTreeSink negative = sink("a");
        negative.startNode(kind(TestKind.ROOT));
        final GreenTreeSink pastEnd = sink("a");
        pastEnd.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> negative.token(kind(TestKind.IDENT), -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> pastEnd.token(kind(TestKind.IDENT), 2, 1)));
    }

    @Test
    @DisplayName("rejects trivia inside a glued token range")
    void rejectsTriviaInsideGluedRange() {
        final GreenTreeSink sink = sink("a b");
        sink.startNode(kind(TestKind.ROOT));

        assertThatThrownBy(() -> sink.token(kind(TestKind.SHR), 0, 3))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("raw token 1 inside the glued token range is trivia");
    }

    @Test
    @DisplayName("validates EOF count, kind and direct root placement")
    void validatesEofEvent() {
        final GreenTreeSink count = sink("");
        count.startNode(kind(TestKind.ROOT));
        final GreenTreeSink kind = sink("");
        kind.startNode(kind(TestKind.ROOT));
        final GreenTreeSink depth = sink("");
        depth.startNode(kind(TestKind.ROOT));
        depth.startNode(kind(TestKind.ENTRY));

        assertAll(
                () -> assertThatThrownBy(() -> count.token(kind(TestKind.EOF), 0, 2))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the end-of-file token event must cover exactly one raw token, found 2"),
                () -> assertThatThrownBy(() -> kind.token(kind(TestKind.IDENT), 0, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the last token event must carry an end-of-file kind, found testkind:IDENT"),
                () -> assertThatThrownBy(() -> depth.token(kind(TestKind.EOF), 0, 1))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("the end-of-file token must sit directly inside the root node, found depth 2"));
    }

    @Test
    @DisplayName("propagates green-layer kind category validation")
    void propagatesKindCategoryValidation() {
        final GreenTreeSink tokenAsNode = sink("a");
        final GreenTreeSink nodeAsToken = sink("a");
        nodeAsToken.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> tokenAsNode.startNode(kind(TestKind.IDENT)))
                        .withMessage("node kind required, got testkind:IDENT"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> nodeAsToken.token(kind(TestKind.ENTRY), 0, 1))
                        .withMessage("token kind required, got testkind:ENTRY"));
    }

    @Test
    @DisplayName("makes the sink unusable after token-kind validation mutates pending trivia")
    void abortsAfterTokenKindValidationFailure() {
        final GreenTreeSink sink = sink("a \n b");
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.IDENT), 0, 1);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> sink.token(kind(TestKind.ENTRY), 4, 1))
                .withMessage("token kind required, got testkind:ENTRY");

        assertThatThrownBy(() -> sink.token(kind(TestKind.IDENT), 4, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("green tree sink already finished");
    }

    @Test
    @DisplayName("rejects null node and token kinds after event-state checks")
    void rejectsNullKind() {
        final GreenTreeSink node = sink("a");
        final GreenTreeSink token = sink("a");
        token.startNode(kind(TestKind.ROOT));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> node.startNode(null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> token.token(null, 0, 1))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("builder rejects null required settings")
    void builderRejectsNullSettings() {
        final TokenBuffer tokens = SinkFixtures.tokens("");
        final GreenTreeSink.Builder builder = GreenTreeSink.builder(tokens);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> GreenTreeSink.builder(null))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.triviaPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.cache(null))
                        .withMessage("cache"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.cancellation(null))
                        .withMessage("cancellation"));
    }

    /**
     * Creates one default sink over tokenized fixture text.
     *
     * @param text the exact source text
     * @return a new sink
     */
    @NotNull
    private static GreenTreeSink sink(@NotNull final String text) {
        return GreenTreeSink.builder(SinkFixtures.tokens(text)).build();
    }
}
