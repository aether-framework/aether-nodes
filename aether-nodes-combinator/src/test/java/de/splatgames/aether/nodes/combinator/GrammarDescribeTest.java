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

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.combinator.TestGrammar.TK;
import static de.splatgames.aether.nodes.combinator.TestGrammar.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic iterative grammar descriptions and their UTF-16 output cap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GrammarDescribeTest {

    @Test
    @DisplayName("leaf shapes use fixed spellings, kind names, contextual text and explicit custom FIRST kinds")
    void describesLeaves() {
        assertAll(
                () -> assertThat(description(Combinators.token(kind(TK.LP))))
                        .isEqualTo("root = `(` ;"),
                () -> assertThat(description(Combinators.text(kind(TK.IDENT))))
                        .isEqualTo("root = IDENT ;"),
                () -> assertThat(description(Combinators.contextual(
                                kind(TK.IDENT), "get", kind(TK.GET))))
                        .isEqualTo("root = `get` ;"),
                () -> assertThat(description(Combinators.succeed("value")))
                        .isEqualTo("root = empty ;"),
                () -> assertThat(description(Combinators.custom(
                                KindSet.of(kind(TK.IDENT), kind(TK.NUMBER)), parser -> null)))
                        .isEqualTo("root = custom(IDENT, NUMBER) ;"));
    }

    @Test
    @DisplayName("composite shapes use literal sequence, choice, repetition and option notation")
    void describesComposites() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final Syntax<String> number = Combinators.text(kind(TK.NUMBER));
        final Syntax<TokenValue> leftParen = Combinators.token(kind(TK.LP)).map(token -> new TokenValue());
        final Syntax<String> sequence = identifier.followedBy(Combinators.token(kind(TK.DOT))).then(identifier);

        assertAll(
                () -> assertThat(description(sequence)).isEqualTo("root = IDENT `.` IDENT ;"),
                () -> assertThat(description(Combinators.anyOf(identifier, number)))
                        .isEqualTo("root = IDENT | NUMBER ;"),
                () -> assertThat(description(Combinators.attemptAnyOf(identifier, number)))
                        .isEqualTo("root = IDENT / NUMBER ;"),
                () -> assertThat(description(identifier.many())).isEqualTo("root = { IDENT } ;"),
                () -> assertThat(description(identifier.atLeastOnce())).isEqualTo("root = { IDENT }+ ;"),
                () -> assertThat(description(identifier.separatedBy(Combinators.token(kind(TK.COMMA)))))
                        .isEqualTo("root = [ IDENT { `,` IDENT } ] ;"),
                () -> assertThat(description(identifier.separatedBy(Combinators.anyOf(
                                Combinators.token(kind(TK.COMMA)), Combinators.token(kind(TK.DOT))))))
                        .isEqualTo("root = [ IDENT { ( `,` | `.` ) IDENT } ] ;"),
                () -> assertThat(description(Combinators.anyOf(identifier, number)
                                .separatedBy(Combinators.token(kind(TK.COMMA)))))
                        .isEqualTo("root = [ ( IDENT | NUMBER ) { `,` ( IDENT | NUMBER ) } ] ;"),
                () -> assertThat(description(identifier.optional())).isEqualTo("root = [ IDENT ] ;"),
                () -> assertThat(description(identifier.orElse("fallback"))).isEqualTo("root = [ IDENT ] ;"),
                () -> assertThat(description(identifier.map(String::toUpperCase)
                                .node(kind(TK.TYPE)).label("type")))
                        .isEqualTo("root = IDENT ;"),
                () -> assertThat(description(Combinators.anyOf(
                                Combinators.anyOf(identifier, number), leftParen)))
                        .isEqualTo("root = ( IDENT | NUMBER ) | `(` ;"),
                () -> assertThat(description(Combinators.anyOf(identifier, number)
                                .followedBy(Combinators.token(kind(TK.DOT)))))
                        .isEqualTo("root = ( IDENT | NUMBER ) `.` ;"));
    }

    @Test
    @DisplayName("recursive signature grammar receives root and reference lines in discovery order")
    void describesSignatureGrammar() {
        final Syntax<String> identifier = Combinators.text(kind(TK.IDENT));
        final SyntaxRef<String> type = Combinators.ref("type");
        type.set(identifier.followedBy(
                Combinators.token(kind(TK.DOT)).then(identifier).many()));
        final Syntax<String> parameter = type.then(identifier);
        final OptionalSyntax<List<String>> parameters = parameter.separatedBy(
                Combinators.token(kind(TK.COMMA)));
        final Syntax<List<String>> signature = type.followedBy(identifier)
                .followedBy(Combinators.token(kind(TK.LP)))
                .then(parameters)
                .followedBy(Combinators.token(kind(TK.RP)));

        final String description = description(signature);

        assertThat(description).isEqualTo("""
                root = type IDENT `(` [ type IDENT { `,` type IDENT } ] `)` ;
                type = IDENT { `.` IDENT } ;""");
    }

    @Test
    @DisplayName("duplicate and unnamed references receive deterministic discovery-order names")
    void assignsReferenceNames() {
        final SyntaxRef<String> firstX = Combinators.ref("x");
        final SyntaxRef<String> secondX = Combinators.ref("x");
        firstX.set(Combinators.text(kind(TK.IDENT)));
        secondX.set(Combinators.text(kind(TK.NUMBER)));
        final SyntaxRef<String> firstUnnamed = Combinators.ref();
        final SyntaxRef<String> secondUnnamed = Combinators.ref();
        firstUnnamed.set(Combinators.text(kind(TK.IDENT)));
        secondUnnamed.set(Combinators.text(kind(TK.NUMBER)));

        assertAll(
                () -> assertThat(description(Combinators.anyOf(firstX, secondX)))
                        .isEqualTo("""
                                root = x | x#2 ;
                                x = IDENT ;
                                x#2 = NUMBER ;"""),
                () -> assertThat(description(Combinators.anyOf(firstUnnamed, secondUnnamed)))
                        .isEqualTo("""
                                root = ref1 | ref2 ;
                                ref1 = IDENT ;
                                ref2 = NUMBER ;"""));
    }

    @Test
    @Timeout(60)
    @DisplayName("a shared DAG reaches the UTF-16 cap without exponential CPU growth")
    void truncatesSharedDagWithoutMaterializingIt() {
        description(sharedDag(15));
        final AtomicReference<String> smallerDescription = new AtomicReference<>();
        final AtomicReference<String> largerDescription = new AtomicReference<>();
        final OptionalSyntax<String> smaller = sharedDag(30);
        final OptionalSyntax<String> larger = sharedDag(40);
        description(smaller);
        description(larger);

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos,
                    cpuNanos(() -> smallerDescription.set(description(smaller))));
            largerCpuNanos = Math.min(largerCpuNanos,
                    cpuNanos(() -> largerDescription.set(description(larger))));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertAll(
                () -> assertThat(largerDescription.get()).hasSize(100_016)
                        .endsWith("\n... (truncated)"),
                () -> assertThat(largerWork)
                        .as("CPU work after adding ten levels beyond the output cap")
                        .isLessThan(smallerWork * 9L));
    }

    @Test
    @DisplayName("truncation never retains half of a surrogate pair at the cap")
    void preservesSurrogateBoundaries() {
        final String fixedText = "a".repeat(99_991) + "😀";
        final SyntaxKind huge = TestGrammar.vocabulary().registry().register(
                "combinator-test", "HUGE_FIXED", KindSpec.fixed(fixedText));

        final String description = description(Combinators.token(huge));
        final int marker = description.indexOf("\n... (truncated)");

        assertAll(
                () -> assertThat(marker).isEqualTo(99_999),
                () -> assertThat(Character.isHighSurrogate(description.charAt(marker - 1))).isFalse(),
                () -> assertThat(description).endsWith("\n... (truncated)"));
    }

    /**
     * Builds a compact shared DAG whose expanded description doubles at each level.
     *
     * @param depth number of sharing levels
     * @return shared optional syntax
     */
    @NotNull
    private static OptionalSyntax<String> sharedDag(final int depth) {
        OptionalSyntax<String> syntax = Combinators.succeed("value");
        for (int index = 0; index < depth; index++) {
            syntax = syntax.then(syntax);
        }
        return syntax;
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
     * Builds and describes one root against the shared test vocabulary.
     *
     * @param root the syntax root
     * @return the deterministic description
     */
    @NotNull
    private static String description(@NotNull final OptionalSyntax<?> root) {
        return Grammar.of(TestGrammar.vocabulary(), root).describe();
    }

    /**
     * Supplies a distinct value type for a covariant parenthesization alternative.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TokenValue {

        /**
         * Creates a branch marker value.
         */
        private TokenValue() {
        }
    }
}
