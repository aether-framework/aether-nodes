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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.CommentMap;
import de.splatgames.aether.nodes.format.comment.CommentRule;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies cancellation before formatting, during the flat walk and during output verification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterCancellationTest {

    @Test
    @DisplayName("pre-cancellation aborts before the node formatter is called")
    void checksCancellationBeforeCallbacks() {
        final AtomicInteger calls = new AtomicInteger();
        final Formatter formatter = Formatter.create((node, context) -> {
            calls.incrementAndGet();
            return Docs.empty();
        }, FormatOptions.builder(CommentTestLanguage.comments()).build());

        assertThatThrownBy(() -> formatter.format(CommentTestLanguage.parse("a=1"), () -> true))
                .isInstanceOf(CancelledException.class);
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("a two-hundred-thousand-token flat node polls cancellation during the driver walk")
    void checksCancellationDuringFlatWalk() {
        final List<GreenElement> tokens = new ArrayList<>(200_000);
        for (int index = 0; index < 200_000; index++) {
            tokens.add(CommentTestLanguage.token(
                    CommentTestLanguage.Kind.VIRTUAL, "", List.of(), List.of()));
        }
        final SyntaxTree tree = CommentTestLanguage.tree(tokens);
        final CommentMap comments = CommentMap.build(
                tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 3;
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final AtomicInteger calls = new AtomicInteger();
        final FormatRun run = new FormatRun(
                tree,
                tree.text(),
                (node, context) -> {
                    calls.incrementAndGet();
                    return Docs.empty();
                },
                FormatOptions.builder(CommentTestLanguage.comments()).build(),
                comments,
                cadence);

        assertThatThrownBy(run::run).isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(3);
        assertThat(calls).hasValue(0);
    }

    @Test
    @DisplayName("separated verbatim regions do not rescan unrelated comments")
    void avoidsRescanningCommentsForVerbatimRegions() {
        final SyntaxTree tree = CommentTestLanguage.parse("= # c\n".repeat(2_048));
        final CommentMap comments = CommentMap.build(
                tree.root(), CommentTestLanguage.comments(), CommentRule.defaults());
        final AtomicInteger polls = new AtomicInteger();
        final CancellationCadence cadence = new CancellationCadence(() -> {
            polls.incrementAndGet();
            return false;
        });
        cadence.start();
        final FormatRun run = new FormatRun(
                tree,
                tree.text(),
                new TestFormatter(),
                FormatOptions.builder(CommentTestLanguage.comments()).build(),
                comments,
                cadence);

        assertThat(run.run()).isNotNull();
        assertThat(polls).hasValueLessThan(20);
    }

    @Test
    @DisplayName("cancellation armed by the verification parser aborts the token check")
    void checksCancellationDuringVerification() {
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger verifierCalls = new AtomicInteger();
        final Cancellation cancellation = armed::get;
        final FormatOptions options = FormatOptions.builder(CommentTestLanguage.comments())
                .verifyWith(text -> {
                    verifierCalls.incrementAndGet();
                    armed.set(true);
                    return CommentTestLanguage.parse(text);
                })
                .build();
        final Formatter formatter = Formatter.create(new TestFormatter(), options);

        assertThatThrownBy(() -> formatter.format(CommentTestLanguage.parse("a=1"), cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(verifierCalls).hasValue(1);
    }
}
