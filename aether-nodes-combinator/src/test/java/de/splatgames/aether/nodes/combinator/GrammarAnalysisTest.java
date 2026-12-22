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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph discovery, FIRST analysis, recursion detection and choice conflicts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GrammarAnalysisTest {

    @Test
    @DisplayName("unset references use caller names and deterministic unnamed names")
    void reportsUnsetReferences() {
        final SyntaxRef<String> named = Combinators.ref("type");
        final SyntaxRef<String> unnamed = Combinators.ref();
        final OptionalSyntax<String> root = named.orElse("named").then(unnamed.orElse("unnamed"));

        final GrammarDefinitionException failure = definitionFailure(root);

        assertThat(failure.problems()).containsExactly(
                "reference type is never set",
                "reference ref2 is never set");
    }

    @Test
    @DisplayName("foreign kinds are reported once in discovery order")
    void reportsForeignKinds() {
        final SyntaxKind foreign = TestGrammar.ForeignKind.KINDS.kind(TestGrammar.ForeignKind.TOKEN);
        final Syntax<String> root = Combinators.text(foreign).then(Combinators.text(foreign));

        final GrammarDefinitionException failure = definitionFailure(root);

        assertThat(failure.problems()).containsExactly(
                "kind " + foreign.qualifiedName()
                        + " belongs to another kind registry than the grammar's vocabulary");
    }

    @Test
    @DisplayName("direct and indirect left recursion report closed reference paths")
    void reportsReferenceCycles() {
        final SyntaxRef<String> direct = Combinators.ref("direct");
        direct.set(direct);
        final SyntaxRef<String> expression = Combinators.ref("expr");
        final SyntaxRef<String> term = Combinators.ref("term");
        expression.set(term);
        term.set(expression);

        assertAll(
                () -> assertThat(definitionFailure(direct).problems())
                        .containsExactly("left recursion: direct -> direct"),
                () -> assertThat(definitionFailure(expression).problems())
                        .containsExactly("left recursion: expr -> term -> expr"));
    }

    @Test
    @DisplayName("labelled indirect recursion reports a definition error before FIRST analysis")
    void reportsLabelledIndirectLeftRecursion() {
        final SyntaxRef<String> first = Combinators.ref("first");
        final SyntaxRef<String> second = Combinators.ref("second");
        first.set(Combinators.attemptAnyOf(second, Combinators.text(kind(TK.IDENT)).label("x")));
        second.set(Combinators.attemptAnyOf(first, Combinators.text(kind(TK.NUMBER)).label("y")));

        assertThat(definitionFailure(first).problems()).containsExactly("left recursion: first -> second -> first");
    }

    @Test
    @DisplayName("nullable prefixes and transparent wrappers do not hide left recursion")
    void reportsLeftRecursionBehindNullableShapes() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final SyntaxRef<String> succeed = Combinators.ref("succeed");
        succeed.set(Combinators.succeed("empty").then(succeed));
        final SyntaxRef<String> optional = Combinators.ref("optional");
        optional.set(identifier.optional().then(optional));
        final SyntaxRef<String> many = Combinators.ref("many");
        many.set(identifier.many().then(many));
        final SyntaxRef<String> wrapped = Combinators.ref("wrapped");
        wrapped.set(wrapped.map(value -> value).node(kind(TK.TYPE)).label("type"));

        assertAll(
                () -> assertThat(definitionFailure(succeed).problems())
                        .containsExactly("left recursion: succeed -> succeed"),
                () -> assertThat(definitionFailure(optional).problems())
                        .containsExactly("left recursion: optional -> optional"),
                () -> assertThat(definitionFailure(many).problems())
                        .containsExactly("left recursion: many -> many"),
                () -> assertThat(definitionFailure(wrapped).problems())
                        .containsExactly("left recursion: wrapped -> wrapped"));
    }

    @Test
    @DisplayName("right recursion after a consuming prefix is accepted")
    void acceptsRightRecursion() {
        final SyntaxRef<String> recursive = Combinators.ref("right");
        recursive.set(Combinators.token(kind(TK.LP)).then(recursive));

        assertThat(Grammar.of(TestGrammar.vocabulary(), recursive)).isNotNull();
    }

    @Test
    @DisplayName("FIRST analysis converges when a later branch reuses an earlier node")
    void analyzesSharedNodesAcrossBranches() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String> call = identifier.followedBy(Combinators.token(kind(TK.LP)));
        final Syntax<String> member = identifier.followedBy(Combinators.token(kind(TK.DOT)));

        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(call, member));

        assertThat(grammar.first().toList()).containsExactly(kind(TK.IDENT));
    }

    @Test
    @DisplayName("nullable analysis follows dependencies when a later branch reuses optional syntax")
    void analyzesSharedNullableNodesAcrossBranches() {
        final OptionalSyntax<String> shared = Combinators.succeed("prefix").map(value -> value);
        final Syntax<String> identifier = shared.then(Combinators.text(kind(TK.IDENT)));
        final OptionalSyntax<String> laterPrefix = shared.then(Combinators.succeed("suffix"));
        final Syntax<String> number = laterPrefix.then(Combinators.text(kind(TK.NUMBER)));

        final Grammar<String> grammar = Grammar.of(TestGrammar.vocabulary(),
                Combinators.attemptAnyOf(identifier, number));

        assertThat(grammar.first().toList()).containsExactly(kind(TK.IDENT), kind(TK.NUMBER));
    }

    @Test
    @Timeout(60)
    @DisplayName("left-recursion analysis CPU work scales with speculative alternative count")
    void analyzesWideSpeculativeChoiceLinearly() {
        final Grammar<String> warmup = Grammar.of(TestGrammar.vocabulary(), wideChoice(1_000));
        assertThat(warmup.first().toList()).containsExactly(kind(TK.IDENT));
        final AtomicReference<Grammar<String>> smaller = new AtomicReference<>();
        final AtomicReference<Grammar<String>> larger = new AtomicReference<>();
        final Syntax<String> smallerRoot = wideChoice(12_500);
        final Syntax<String> largerRoot = wideChoice(50_000);
        assertThat(Grammar.of(TestGrammar.vocabulary(), smallerRoot).first().toList()).containsExactly(kind(TK.IDENT));
        assertThat(Grammar.of(TestGrammar.vocabulary(), largerRoot).first().toList()).containsExactly(kind(TK.IDENT));

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos,
                    cpuNanos(() -> smaller.set(Grammar.of(TestGrammar.vocabulary(), smallerRoot))));
            largerCpuNanos = Math.min(largerCpuNanos,
                    cpuNanos(() -> larger.set(Grammar.of(TestGrammar.vocabulary(), largerRoot))));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertAll(
                () -> assertThat(larger.get().first().toList()).containsExactly(kind(TK.IDENT)),
                () -> assertThat(largerWork)
                        .as("CPU work for four times as many speculative alternatives")
                        .isLessThan(smallerWork * 9L));
    }

    @Test
    @Timeout(60)
    @DisplayName("FIRST-analysis CPU work scales with labelled reference-chain length")
    void analyzesLongLabelledReferenceChain() {
        final Grammar<String> warmup = Grammar.of(TestGrammar.vocabulary(), labelledReferenceChain(50));
        assertThat(warmup.first().toList()).containsExactly(kind(TK.IDENT), kind(TK.NUMBER));
        final AtomicReference<Grammar<String>> smaller = new AtomicReference<>();
        final AtomicReference<Grammar<String>> larger = new AtomicReference<>();
        final Syntax<String> smallerRoot = labelledReferenceChain(250);
        final Syntax<String> largerRoot = labelledReferenceChain(1_000);
        assertThat(Grammar.of(TestGrammar.vocabulary(), smallerRoot).first().toList())
                .containsExactly(kind(TK.IDENT), kind(TK.NUMBER));
        assertThat(Grammar.of(TestGrammar.vocabulary(), largerRoot).first().toList())
                .containsExactly(kind(TK.IDENT), kind(TK.NUMBER));

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos,
                    cpuNanos(() -> smaller.set(Grammar.of(TestGrammar.vocabulary(), smallerRoot))));
            largerCpuNanos = Math.min(largerCpuNanos,
                    cpuNanos(() -> larger.set(Grammar.of(TestGrammar.vocabulary(), largerRoot))));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertAll(
                () -> assertThat(larger.get().first().toList())
                        .containsExactly(kind(TK.IDENT), kind(TK.NUMBER)),
                () -> assertThat(largerWork)
                        .as("CPU work for four times as many labelled references")
                        .isLessThan(smallerWork * 9L));
    }

    @Test
    @DisplayName("deterministic choices reject shared unguarded kinds")
    void rejectsSharedUnguardedFirstKind() {
        final Syntax<String> first = Combinators.text(kind(TK.IDENT));
        final Syntax<String> second = Combinators.token(kind(TK.IDENT)).map(token -> "token");

        final GrammarDefinitionException failure = definitionFailure(Combinators.anyOf(first, second));

        assertThat(failure.problems()).containsExactly(
                "in root: anyOf alternatives 1 and 2 can both start with identifier; "
                        + "use attemptAnyOf or factor out the common prefix");
    }

    @Test
    @DisplayName("equal contextual guards conflict while distinct guards and a plain identifier do not")
    void analyzesContextualGuards() {
        final Syntax<String> getOne = Combinators.contextual(
                kind(TK.IDENT), "get", kind(TK.IDENT)).map(token -> "one");
        final Syntax<String> getTwo = Combinators.contextual(
                kind(TK.IDENT), "get", kind(TK.IDENT)).map(token -> "two");
        final Syntax<String> set = Combinators.contextual(
                kind(TK.IDENT), "set", kind(TK.IDENT)).map(token -> "set");
        final Syntax<String> plain = Combinators.text(kind(TK.IDENT));

        assertAll(
                () -> assertThat(definitionFailure(Combinators.anyOf(getOne, getTwo)).problems())
                        .containsExactly("in root: anyOf alternatives 1 and 2 can both start with `get`; "
                                + "use attemptAnyOf or factor out the common prefix"),
                () -> assertThat(Grammar.of(TestGrammar.vocabulary(), Combinators.anyOf(getOne, set)))
                        .isNotNull(),
                () -> assertThat(Grammar.of(TestGrammar.vocabulary(), Combinators.anyOf(getOne, plain)))
                        .isNotNull(),
                () -> assertThat(Grammar.of(TestGrammar.vocabulary(),
                                Combinators.attemptAnyOf(plain, plain)))
                        .isNotNull());
    }

    @Test
    @DisplayName("multi-problem messages list eight of nine deterministic conflicts")
    void boundsConflictMessage() {
        final Syntax<String> i1 = Combinators.text(kind(TK.IDENT));
        final Syntax<String> i2 = Combinators.text(kind(TK.IDENT));
        final Syntax<String> i3 = Combinators.text(kind(TK.IDENT));
        final Syntax<String> i4 = Combinators.text(kind(TK.IDENT));
        final Syntax<String> n1 = Combinators.text(kind(TK.NUMBER));
        final Syntax<String> n2 = Combinators.text(kind(TK.NUMBER));
        final Syntax<String> n3 = Combinators.text(kind(TK.NUMBER));

        final GrammarDefinitionException failure = definitionFailure(
                Combinators.anyOf(i1, i2, i3, i4, n1, n2, n3));

        assertAll(
                () -> assertThat(failure.problems()).hasSize(9),
                () -> assertThat(failure.getMessage()).startsWith("9 grammar problems: ")
                        .endsWith("; and 1 more"));
    }

    @Test
    @DisplayName("root FIRST includes contextual source kinds and empty success has no FIRST kind")
    void exposesRootFirstSet() {
        final Grammar<String> contextual = Grammar.of(TestGrammar.vocabulary(),
                Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "get"));
        final Grammar<String> empty = Grammar.of(TestGrammar.vocabulary(), Combinators.succeed("empty"));

        assertAll(
                () -> assertThat(contextual.first().toList()).containsExactly(kind(TK.IDENT)),
                () -> assertThat(empty.first().isEmpty()).isTrue());
    }

    /**
     * Creates one speculative choice whose alternatives share a single leaf.
     *
     * @param alternatives number of alternatives
     * @return wide speculative-choice root
     */
    @NotNull
    @SuppressWarnings({"unchecked", "rawtypes", "varargs"})
    private static Syntax<String> wideChoice(final int alternatives) {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String>[] rest = new Syntax[alternatives - 1];
        Arrays.fill(rest, identifier);
        return Combinators.attemptAnyOf(identifier, rest);
    }

    /**
     * Creates one labelled optional-token prefix chain ending in a number.
     *
     * @param length number of references in the chain
     * @return first reference
     */
    @NotNull
    private static Syntax<String> labelledReferenceChain(final int length) {
        final List<SyntaxRef<String>> references = new ArrayList<>(length);
        for (int index = 0; index < length; index++) {
            references.add(Combinators.ref("r" + index));
        }
        references.getLast().set(Combinators.token(kind(TK.IDENT)).label("l" + (length - 1)).optional()
                .then(Combinators.text(kind(TK.NUMBER))));
        for (int index = references.size() - 2; index >= 0; index--) {
            references.get(index).set(Combinators.token(kind(TK.IDENT)).label("l" + index).optional()
                    .then(references.get(index + 1)));
        }
        return references.getFirst();
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }

    /**
     * Captures the expected definition exception for one root.
     *
     * @param root the invalid root graph
     * @return the thrown definition exception
     */
    @NotNull
    private static GrammarDefinitionException definitionFailure(@NotNull final OptionalSyntax<?> root) {
        final Throwable failure = org.assertj.core.api.Assertions.catchThrowable(
                () -> Grammar.of(TestGrammar.vocabulary(), root));
        assertThat(failure).isInstanceOf(GrammarDefinitionException.class);
        return (GrammarDefinitionException) failure;
    }
}
