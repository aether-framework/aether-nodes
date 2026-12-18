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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies cancellation before and during full and incremental lexer work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalRelexerCancellationTest {

    @Test
    @DisplayName("pre-cancelled tokenize and relex calls abort before producing a result")
    void honorsPreCancelledCalls() {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART,
                RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.options(table));
        final SourceUnit beforeUnit = RelexTestLanguage.unit("a + b");
        final TokenBuffer previous = relexer.tokenize(beforeUnit);
        final TextReplacement edit = new TextReplacement(TextRange.empty(5), "c");
        final SourceUnit afterUnit = RelexTestLanguage.unit(edit.applyTo("a + b"));
        final Cancellation cancelled = () -> true;

        assertThatThrownBy(() -> relexer.tokenize(afterUnit, cancelled))
                .isInstanceOf(CancelledException.class);
        assertThatThrownBy(() -> relexer.relex(previous, afterUnit, TextDelta.of(edit), cancelled))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("configured cancellation is combined with per-call cancellation")
    void combinesConfiguredCancellation() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withCancellation(() -> true);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);

        assertThatThrownBy(() -> relexer.tokenize(RelexTestLanguage.unit("a")))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("cancellation during a long relex aborts at a bounded poll")
    @Timeout(60)
    void cancelsDuringLongRelex() {
        final String text = "a ".repeat(60_000);
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART,
                RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.options(table));
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        final TextReplacement edit = new TextReplacement(TextRange.empty(60_000), "\"");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(text));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 100;

        assertThatThrownBy(() -> relexer.relex(previous, changed, TextDelta.of(edit), cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(100);
    }
}
