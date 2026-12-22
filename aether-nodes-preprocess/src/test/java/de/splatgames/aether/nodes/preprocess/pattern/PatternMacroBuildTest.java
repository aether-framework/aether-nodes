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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pattern-definition diagnostics, anchors, builder defaults, and immutable snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternMacroBuildTest {

    @Test
    @DisplayName("duplicate binders report AN0469 at the later declaration")
    void reportsDuplicateBinders() {
        final Span first = Span.of(0, 1, 2);
        final Span second = Span.of(0, 3, 4);
        final MacroRule rule = rule(
                List.of(
                        new MatcherNode.Bind("x", Fragment.tokenTree(), first),
                        new MatcherNode.Bind("x", Fragment.tokenTree(), second)),
                List.of());

        final Diagnostic diagnostic = onlyDiagnostic(rule);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0469"),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo("duplicate metavariable `x`"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(second));
    }

    @Test
    @DisplayName("nullable repetition bodies report AN0467")
    void reportsEmptyRepetition() {
        final Span site = Span.of(0, 2, 3);
        final MatcherNode.Repeat inner = new MatcherNode.Repeat(
                List.of(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), "a")),
                null, RepeatKind.ZERO_OR_MORE, null);
        final MacroRule rule = rule(
                List.of(new MatcherNode.Repeat(List.of(inner), null, RepeatKind.ZERO_OR_MORE, site)),
                List.of());

        final Diagnostic diagnostic = onlyDiagnostic(rule);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0467"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("repetition can match an empty sequence"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(site));
    }

    @Test
    @DisplayName("unknown and shallower metavariable uses report AN0465 and AN0462")
    void reportsVariableUseErrors() {
        final Span shallow = Span.of(0, 4, 5);
        final Span unknown = Span.of(0, 6, 7);
        final MacroRule rule = rule(
                List.of(new MatcherNode.Repeat(
                        List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())),
                        null, RepeatKind.ZERO_OR_MORE, null)),
                List.of(new TranscriberNode.Var("x", shallow), new TranscriberNode.Var("z", unknown)));
        final Diagnostics diagnostics = Diagnostics.create();

        final PatternMacro macro = PatternMacro.builder("m").rule(rule).build(diagnostics);

        assertAll(
                () -> assertThat(macro).isNull(),
                () -> assertThat(diagnostics.snapshot().all()).extracting(value -> value.code().id())
                        .containsExactly("AN0465", "AN0462"),
                () -> assertThat(diagnostics.snapshot().all()).extracting(Diagnostic::anchorSpan)
                        .containsExactly(unknown, shallow),
                () -> assertThat(MiniRules.messages(diagnostics)).containsExactly(
                        "unknown metavariable `z`",
                        "metavariable `x` is used at repetition depth 0 but bound at depth 1"));
    }

    @Test
    @DisplayName("output repetitions without deeper variables report AN0464")
    void reportsUndrivenOutputRepetition() {
        final Span site = Span.of(0, 8, 9);
        final MacroRule rule = rule(
                List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())),
                List.of(new TranscriberNode.RepeatOut(
                        List.of(new TranscriberNode.Var("x", null)), null, site)));

        final Diagnostic diagnostic = onlyDiagnostic(rule);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN0464"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("repetition in the transcriber uses no repeating metavariable"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(site));
    }

    @Test
    @DisplayName("fragment follow restrictions report every disallowed immediate follower")
    void reportsFollowRestrictions() {
        final FollowSet follow = new FollowSet(
                "expr",
                KindSet.of(MiniRules.kind(MiniRules.Kind.COMMA), MiniRules.kind(MiniRules.Kind.SEMICOLON)),
                Set.of("=>"));
        final MacroRule adjacent = MiniRules.rule("$e:expr $f:expr", "");
        final MacroRule loop = MiniRules.rule("$($e:expr)* a", "");
        final Diagnostics diagnostics = Diagnostics.create();

        final PatternMacro macro = PatternMacro.builder("m")
                .rule(adjacent)
                .rule(loop)
                .followSets(List.of(follow))
                .build(diagnostics);

        assertAll(
                () -> assertThat(macro).isNull(),
                () -> assertThat(MiniRules.codes(diagnostics)).containsExactly("AN0466", "AN0466", "AN0466"),
                () -> assertThat(MiniRules.messages(diagnostics)).containsExactly(
                        "fragment `$e:expr` may not be followed by `$f:expr`",
                        "fragment `$e:expr` may not be followed by `$e:expr`",
                        "fragment `$e:expr` may not be followed by `a`"));
    }

    @Test
    @DisplayName("optional fragment bodies do not loop back in follow-set checks")
    void permitsOptionalFragmentBeforeAllowedFollower() {
        final FollowSet follow = new FollowSet(
                "expr",
                KindSet.of(MiniRules.kind(MiniRules.Kind.SEMICOLON)),
                Set.of());
        final Diagnostics diagnostics = Diagnostics.create();

        final PatternMacro macro = PatternMacro.builder("m")
                .rule(MiniRules.rule("$($e:expr)? ;", ""))
                .followSets(List.of(follow))
                .build(diagnostics);

        assertAll(
                () -> assertThat(macro).isNotNull(),
                () -> assertThat(diagnostics.snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("build collects independent errors from every rule")
    void collectsAllRuleErrors() {
        final MacroRule unknown = MiniRules.rule("", "$z");
        final MacroRule duplicate = MiniRules.rule("$x:tt $x:tt", "");
        final Diagnostics diagnostics = Diagnostics.create();

        final PatternMacro macro = PatternMacro.builder("m")
                .rule(unknown)
                .rule(duplicate)
                .build(diagnostics);

        assertAll(
                () -> assertThat(macro).isNull(),
                () -> assertThat(MiniRules.codes(diagnostics)).containsExactly("AN0465", "AN0469"));
    }

    @Test
    @Timeout(60)
    @DisplayName("deep repetition-chain compilation scales with matcher depth")
    void compilesDeepRepetitionChainsLinearly() {
        final MacroRule warmup = nestedRule(1_000);
        final MacroRule smaller = nestedRule(25_000);
        final MacroRule larger = nestedRule(100_000);
        compile(warmup);
        compile(smaller);
        compile(larger);

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> compile(smaller)));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> compile(larger)));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertThat(largerWork)
                .as("CPU work for four times as many nested repetition nodes")
                .isLessThan(smallerWork * 9L);
    }

    @Test
    @DisplayName("builder defaults and setters are snapshotted into each successful build")
    void appliesBuilderDefaultsAndSnapshots() {
        final MacroRule rule = MiniRules.rule("", "");
        final FollowSet follow = new FollowSet(
                "tt", KindSet.of(MiniRules.kind(MiniRules.Kind.COMMA)), Set.of());
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro.Builder builder = PatternMacro.builder("m").rule(rule);
        final PatternMacro defaults = builder.build(diagnostics);
        final PatternMacro configured = builder
                .hygiene(HygieneMode.CALL_SITE)
                .shape(InvocationShape.OBJECT_LIKE)
                .introducer(MiniRules.kind(MiniRules.Kind.BANG))
                .definition(Span.of(0, 0, 1))
                .followSets(List.of(follow))
                .maxMatchStates(16)
                .build(diagnostics);

        assertAll(
                () -> assertThat(defaults).isNotNull(),
                () -> assertThat(defaults.hygiene()).isEqualTo(HygieneMode.MIXED_SITE),
                () -> assertThat(defaults.shape()).isEqualTo(InvocationShape.DELIMITED),
                () -> assertThat(defaults.introducer()).isNull(),
                () -> assertThat(defaults.definition()).isNull(),
                () -> assertThat(defaults.followSets()).isEmpty(),
                () -> assertThat(defaults.maxMatchStates()).isEqualTo(4_096),
                () -> assertThat(configured.hygiene()).isEqualTo(HygieneMode.CALL_SITE),
                () -> assertThat(configured.shape()).isEqualTo(InvocationShape.OBJECT_LIKE),
                () -> assertThat(configured.followSets()).containsExactly(follow),
                () -> assertThat(configured.maxMatchStates()).isEqualTo(16),
                () -> assertThat(configured.asProceduralMacro()).isSameAs(configured.asProceduralMacro()),
                () -> assertThat(configured.toString()).isEqualTo("PatternMacro[m, 1 rules]"),
                () -> assertThat(diagnostics.snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("builder rejects unsupported shape limits duplicates nulls and missing rules")
    void validatesBuilderArguments() {
        final FollowSet follow = new FollowSet(
                "tt", KindSet.of(MiniRules.kind(MiniRules.Kind.COMMA)), Set.of());

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> PatternMacro.builder("")),
                () -> assertThatNullPointerException().isThrownBy(() -> PatternMacro.builder(null)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> PatternMacro.builder("m").build(Diagnostics.create())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> PatternMacro.builder("m").shape(InvocationShape.PARENTHESIZED)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> PatternMacro.builder("m").maxMatchStates(15)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> PatternMacro.builder("m").maxMatchStates(1_048_577)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> PatternMacro.builder("m").followSets(List.of(follow, follow))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> PatternMacro.builder("m").rule(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> PatternMacro.builder("m").hygiene(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> PatternMacro.builder("m").shape(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> PatternMacro.builder("m").followSets(null)));
    }

    /**
     * Creates one matcher with the requested repetition depth.
     *
     * @param depth number of enclosing repetition nodes
     * @return rule containing one deepest binder
     */
    @NotNull
    private static MacroRule nestedRule(final int depth) {
        MatcherNode node = MatcherNode.Bind.of("x", Fragment.tokenTree());
        for (int index = 0; index < depth; index++) {
            node = MatcherNode.Repeat.of(List.of(node), null, RepeatKind.ONE_OR_MORE);
        }
        return new MacroRule(List.of(node), List.of(), MiniRules.tokens(""), null);
    }

    /**
     * Compiles one valid fixture rule and rejects any unexpected diagnostic.
     *
     * @param rule valid fixture rule
     * @return compiled macro
     * @throws AssertionError if compilation fails or reports a diagnostic
     */
    @NotNull
    private static PatternMacro compile(@NotNull final MacroRule rule) {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = PatternMacro.builder("m").rule(rule).build(diagnostics);
        if (macro == null || !diagnostics.snapshot().all().isEmpty()) {
            throw new AssertionError("valid deep repetition rule did not compile cleanly");
        }
        return macro;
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
     * Creates a rule over a harmless definition buffer.
     *
     * @param matcher matcher nodes
     * @param transcriber transcriber nodes
     * @return the rule
     */
    @NotNull
    private static MacroRule rule(@NotNull final List<MatcherNode> matcher,
            @NotNull final List<TranscriberNode> transcriber) {
        return new MacroRule(matcher, transcriber, MiniRules.tokens(""), null);
    }

    /**
     * Builds one invalid rule and returns its sole diagnostic.
     *
     * @param rule invalid rule
     * @return the sole emitted diagnostic
     */
    @NotNull
    private static Diagnostic onlyDiagnostic(@NotNull final MacroRule rule) {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = PatternMacro.builder("m").rule(rule).build(diagnostics);
        assertThat(macro).isNull();
        assertThat(diagnostics.snapshot().all()).hasSize(1);
        return diagnostics.snapshot().all().getFirst();
    }
}
