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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.InvocationShape;
import de.splatgames.aether.nodes.preprocess.token.MacroInvocation;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenEmitter;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token-engine pattern expansion, recursion, diagnostics, transcription, and definition materialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternExpansionTest {

    @Test
    @DisplayName("separated captures transcribe as definition and argument tokens")
    void expandsSeparatedList() {
        final PatternMacro macro = MiniRules.macro(
                "vec", MiniRules.rule("$($x:tt),*", "[ $($x),* ]"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "vec(a,b,c)");

        assertAll(
                () -> assertThat(MiniRules.spellings(run.output())).isEqualTo("[ a , b , c ]"),
                () -> assertThat(run.diagnostics().snapshot().all()).isEmpty(),
                () -> assertThat(run.output().sources().isInDefinitionBody(run.output().location(0))).isTrue(),
                () -> assertThat(run.output().sources().isInDefinitionBody(run.output().location(1))).isFalse());
    }

    @Test
    @DisplayName("recursive pattern macros rescan their own unpainted output")
    void expandsRecursiveCounter() {
        final PatternMacro count = macroWithBang(
                "count",
                MiniRules.rule("", "0"),
                MiniRules.rule("$x:tt $($r:tt)*", "1 + count ! ( $($r)* )"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(count), "count!(a b c)");

        assertAll(
                () -> assertThat(MiniRules.spellings(run.output())).isEqualTo("1 + 1 + 1 + 0"),
                () -> assertThat(run.diagnostics().snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("pattern output rescans with following source tokens")
    void rescansPatternExpansionWithSourceSuffix() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "m"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(a)(b)(c) ;");

        assertAll(
                () -> assertThat(MiniRules.spellings(run.output())).isEqualTo("m ;"),
                () -> assertThat(run.diagnostics().snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("unbounded recursive pattern macros stop at the configured expansion depth")
    void boundsUnboundedRecursion() {
        final PatternMacro macro = macroWithBang("m", MiniRules.rule("", "m ! ( )"));
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxExpansionDepth(8);
        final MiniRules.Run abort = MiniRules.run(MiniRules.engine(
                limits, OverflowAction.ABORT, ProvenanceDetail.FULL, macro), "m!()");
        final MiniRules.Run continuation = MiniRules.run(MiniRules.engine(
                limits, OverflowAction.CONTINUE, ProvenanceDetail.FULL, macro), "m!()");

        assertAll(
                () -> assertThat(MiniRules.codes(abort.diagnostics())).contains("AN0483"),
                () -> assertThat(MiniRules.codes(continuation.diagnostics())).contains("AN0483"));
    }

    @Test
    @DisplayName("doubling recursion stops at the configured step and live-output limits")
    void boundsDoublingRecursion() {
        final PatternMacro macro = macroWithBang("m", MiniRules.rule("", "m ! ( ) m ! ( )"));
        final PreprocessLimits stepLimit = PreprocessLimits.defaults()
                .withMaxSteps(20)
                .withMaxOutputTokens(1_000);
        final PreprocessLimits outputLimit = PreprocessLimits.defaults()
                .withMaxSteps(1_000_000)
                .withMaxOutputTokens(20);

        final MiniRules.Run steps = MiniRules.run(MiniRules.engine(
                stepLimit, OverflowAction.ABORT, ProvenanceDetail.FULL, macro), "m!()");
        final MiniRules.Run output = MiniRules.run(MiniRules.engine(
                outputLimit, OverflowAction.ABORT, ProvenanceDetail.FULL, macro), "m!()");

        assertAll(
                () -> assertThat(MiniRules.codes(steps.diagnostics())).contains("AN0480"),
                () -> assertThat(MiniRules.codes(output.diagnostics())).contains("AN0481"));
    }

    @Test
    @DisplayName("no match reports AN0460 with at most three furthest rule notes")
    void reportsNoMatch() {
        final PatternMacro macro = MiniRules.macro(
                "m",
                MiniRules.rule("a b c", ""),
                MiniRules.rule("a b", ""),
                MiniRules.rule("a", ""),
                MiniRules.rule("z", ""));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(a b x)");
        final Diagnostic diagnostic = run.diagnostics().snapshot().all().getFirst();

        assertAll(
                () -> assertThat(MiniRules.codes(run.diagnostics())).containsExactly("AN0460"),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("no rule of macro `m` matches this invocation"),
                () -> assertThat(diagnostic.notes()).hasSize(3),
                () -> assertThat(diagnostic.notes().stream()
                        .map(note -> note.message().toPlainString())
                        .toList())
                        .containsExactly(
                                "rule 1 expected `c` here",
                                "rule 2 expected end of macro input here",
                                "rule 3 expected end of macro input here"));
    }

    @Test
    @DisplayName("local ambiguity reports AN0461 and does not try a later rule")
    void reportsAmbiguity() {
        final PatternMacro macro = MiniRules.macro(
                "m",
                MiniRules.rule("$($i:ident)* $j:ident", ""),
                MiniRules.rule("$x:tt", "$x"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(a)");

        assertAll(
                () -> assertThat(MiniRules.codes(run.diagnostics())).containsExactly("AN0461"),
                () -> assertThat(MiniRules.messages(run.diagnostics())).containsExactly(
                        "local ambiguity in macro `m`: multiple parsing options: $i:ident or $j:ident"));
    }

    @Test
    @DisplayName("mismatched repetition counts report AN0463 before that repetition emits output")
    void reportsRepetitionCountMismatch() {
        final PatternMacro macro = MiniRules.macro(
                "m", MiniRules.rule("[$($a:tt)*] [$($b:tt)*]", "$($a $b)*"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m([x y] [z])");

        assertAll(
                () -> assertThat(MiniRules.codes(run.diagnostics())).containsExactly("AN0463"),
                () -> assertThat(MiniRules.messages(run.diagnostics())).containsExactly(
                        "metavariable `a` repeats 2 times but `b` repeats 1 times"));
    }

    @Test
    @DisplayName("a depth-zero capture may be repeated at a deeper output level")
    void repeatsShallowerBinding() {
        final PatternMacro macro = MiniRules.macro(
                "m", MiniRules.rule("$y:tt $($x:tt)*", "$($y $x)*"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(a b c)");

        assertAll(
                () -> assertThat(MiniRules.spellings(run.output())).isEqualTo("a b a c"),
                () -> assertThat(run.diagnostics().snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("object-like macros match an empty synthetic input")
    void expandsObjectLikeMacro() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro object = PatternMacro.builder("empty")
                .shape(InvocationShape.OBJECT_LIKE)
                .rule(MiniRules.rule("", "z"))
                .build(diagnostics);
        final PatternMacro rejecting = PatternMacro.builder("needs")
                .shape(InvocationShape.OBJECT_LIKE)
                .rule(MiniRules.rule("a", "z"))
                .build(diagnostics);

        final MiniRules.Run expanded = MiniRules.run(MiniRules.engine(object), "empty x");
        final MiniRules.Run failed = MiniRules.run(MiniRules.engine(rejecting), "needs x");

        assertAll(
                () -> assertThat(MiniRules.spellings(expanded.output())).isEqualTo("z x"),
                () -> assertThat(expanded.diagnostics().snapshot().all()).isEmpty(),
                () -> assertThat(MiniRules.codes(failed.diagnostics())).containsExactly("AN0460"));
    }

    @Test
    @DisplayName("an introducer is required before a delimited invocation")
    void requiresIntroducer() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = PatternMacro.builder("vec")
                .introducer(MiniRules.kind(MiniRules.Kind.BANG))
                .rule(MiniRules.rule("$x:tt", "$x"))
                .build(diagnostics);
        final TokenPreprocessor engine = MiniRules.engine(macro);

        final MiniRules.Run plain = MiniRules.run(engine, "vec(a)");
        final MiniRules.Run incomplete = MiniRules.run(engine, "vec!");
        final MiniRules.Run introduced = MiniRules.run(engine, "vec!(a)");

        assertAll(
                () -> assertThat(MiniRules.spellings(plain.output())).isEqualTo("vec ( a )"),
                () -> assertThat(MiniRules.spellings(incomplete.output())).isEqualTo("vec !"),
                () -> assertThat(MiniRules.spellings(introduced.output())).isEqualTo("a"));
    }

    @Test
    @DisplayName("a cancelled request stops a pattern macro engine run")
    void propagatesCancelledRequest() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "$x"));
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.rules", "m(a)"));
        final Diagnostics diagnostics = Diagnostics.create();
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();

        assertThatExceptionOfType(CancelledException.class).isThrownBy(() -> MiniRules.engine(macro).run(
                PreprocessRequest.of(root, diagnostics).withCancellation(cancellation.token()), MacroTable.empty()));
    }

    @Test
    @DisplayName("matcher state exhaustion reports AN0468 through the engine")
    void reportsMatcherStateLimit() {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = PatternMacro.builder("m")
                .rule(MiniRules.rule(
                        "$(a)? $(a)? $(a)? $(a)? $(a)? $(a)? $(a)? $(a)? b", ""))
                .maxMatchStates(16)
                .build(diagnostics);

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(b)");

        assertAll(
                () -> assertThat(MiniRules.codes(run.diagnostics())).containsExactly("AN0468"),
                () -> assertThat(MiniRules.messages(run.diagnostics())).containsExactly(
                        "macro `m` needs more than 16 match states"));
    }

    @Test
    @DisplayName("foreign definition tokens materialize once per input in a run")
    void materializesForeignDefinitionOnce() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "prefix $x"));

        final MiniRules.Run run = MiniRules.run(MiniRules.engine(macro), "m(a) m(b)");
        final List<SourceUnit> definitions = run.output().sources().units().stream()
                .filter(unit -> unit.name().equals("<definition of m>"))
                .toList();

        assertAll(
                () -> assertThat(MiniRules.spellings(run.output())).isEqualTo("prefix a prefix b"),
                () -> assertThat(definitions).hasSize(1),
                () -> assertThat(definitions.getFirst().text().asString()).isEqualTo("prefix $x"));
    }

    @Test
    @DisplayName("definition rows captured in an earlier run are materialized in the next run")
    void materializesDefinitionRowsFromEarlierRun() {
        final CapturingMacro capture = new CapturingMacro();
        final SourceMap firstSources = SourceMap.create();
        final SourceUnit firstRoot = firstSources.addRoot(SourceText.of("first.rules", "capture(prefix)"));
        final Diagnostics firstDiagnostics = Diagnostics.create();
        MiniRules.engine().run(
                PreprocessRequest.of(firstRoot, firstDiagnostics),
                MacroTable.of(List.of(capture)));
        final TokenSlice stored = capture.captured();
        final MacroRule rule = new MacroRule(
                List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())),
                List.of(
                        new TranscriberNode.Copy(stored.from(), stored.to()),
                        new TranscriberNode.Var("x", null)),
                stored.tokens(),
                null);
        final PatternMacro macro = MiniRules.macro("m", rule);

        final MiniRules.Run second = MiniRules.run(MiniRules.engine(macro), "m(a)");

        assertAll(
                () -> assertThat(MiniRules.spellings(second.output())).isEqualTo("prefix a"),
                () -> assertThat(firstDiagnostics.snapshot().all()).isEmpty(),
                () -> assertThat(second.diagnostics().snapshot().all()).isEmpty(),
                () -> assertThat(second.output().sources().units())
                        .anyMatch(unit -> unit.name().equals("<definition of m>")));
    }

    @Test
    @DisplayName("a foreign definition from another kind registry is rejected as API misuse")
    void rejectsForeignDefinitionRegistry() {
        final EnumKinds<ForeignKind> kinds = EnumKinds.of(ForeignKind.class);
        final Lexer lexer = Lexer.of(kinds, context -> {
            context.advance();
            return ForeignKind.IDENT;
        });
        final TokenBuffer definition = Tokenizer.tokenize(
                SourceText.of("foreign.rules", "x"), kinds.vocabulary(), lexer);
        final MacroRule rule = new MacroRule(
                List.of(),
                List.of(new TranscriberNode.Copy(0, 1)),
                definition,
                null);
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro macro = PatternMacro.builder("m")
                .shape(InvocationShape.OBJECT_LIKE)
                .rule(rule)
                .build(diagnostics);

        assertThatIllegalArgumentException().isThrownBy(
                        () -> MiniRules.run(MiniRules.engine(macro), "m"))
                .withMessage("definition tokens use another kind registry");
    }

    @Test
    @DisplayName("foreign definition source limits become AN0010 instead of escaping the run")
    void convertsDefinitionSourceLimits() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "prefix $x"));
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        final SourceUnit root = sources.addRoot(SourceText.of("main.rules", "m(a)"));
        final Diagnostics diagnostics = Diagnostics.create();

        final ExpandedTokens output = MiniRules.engine(macro).run(
                PreprocessRequest.of(root, diagnostics), MacroTable.empty());

        assertAll(
                () -> assertThat(MiniRules.codes(diagnostics)).containsExactly("AN0010"),
                () -> assertThat(output.errorProof()).isNotNull());
    }

    @Test
    @DisplayName("a live definition buffer keeps its existing source unit")
    void copiesLiveDefinitionWithoutSyntheticUnit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit definitionUnit = sources.addRoot(SourceText.of("definition.rules", "prefix"));
        final TokenBuffer definitionTokens = MiniRules.tokens(definitionUnit);
        final MacroRule rule = new MacroRule(
                List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())),
                List.of(new TranscriberNode.Copy(0, 1), new TranscriberNode.Var("x", null)),
                definitionTokens,
                definitionUnit.span());
        final PatternMacro macro = MiniRules.macro("m", rule);
        final SourceUnit root = sources.addRoot(SourceText.of("main.rules", "m(a)"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = MiniRules.engine(macro).run(
                PreprocessRequest.of(root, diagnostics), MacroTable.empty());

        assertAll(
                () -> assertThat(MiniRules.spellings(output)).isEqualTo("prefix a"),
                () -> assertThat(output.sources().units())
                        .noneMatch(unit -> unit.name().equals("<definition of m>")),
                () -> assertThat(output.sources().spelling(output.location(0)).unit())
                        .isEqualTo(definitionUnit.id()));
    }

    /**
     * Builds a fixture macro that requires the conventional exclamation introducer.
     *
     * @param name macro name
     * @param rules ordered rules
     * @return validated macro
     */
    @NotNull
    private static PatternMacro macroWithBang(@NotNull final String name,
            @NotNull final MacroRule... rules) {
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro.Builder builder = PatternMacro.builder(name)
                .introducer(MiniRules.kind(MiniRules.Kind.BANG));
        for (final MacroRule rule : rules) {
            builder.rule(rule);
        }
        final PatternMacro macro = builder.build(diagnostics);
        if (macro == null) {
            throw new IllegalArgumentException("invalid fixture macro: " + MiniRules.messages(diagnostics));
        }
        return macro;
    }

    /**
     * Captures a callback argument so its session-owned row input can become a later definition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CapturingMacro implements ProceduralMacro {

        /**
         * Stores the captured callback slice after the first run.
         */
        @Nullable
        private TokenSlice captured;

        /**
         * Returns the fixture lookup name.
         *
         * @return {@code capture}
         */
        @NotNull
        @Override
        public String name() {
            return "capture";
        }

        /**
         * Selects one whole delimiter group as the callback argument.
         *
         * @return {@link InvocationShape#DELIMITED}
         */
        @NotNull
        @Override
        public InvocationShape shape() {
            return InvocationShape.DELIMITED;
        }

        /**
         * Retains the invocation's row-backed argument for a later preprocessing run.
         *
         * @param invocation callback-scoped invocation
         * @param out unused callback emitter
         * @return a successful empty expansion
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final MacroInvocation invocation,
                @NotNull final TokenEmitter out) {
            this.captured = invocation.argument(0);
            return MacroResult.expanded();
        }

        /**
         * Returns the slice captured by the completed first run.
         *
         * @return the session-owned argument slice
         * @throws IllegalStateException if no invocation has been captured
         */
        @NotNull
        private TokenSlice captured() {
            if (this.captured == null) {
                throw new IllegalStateException("no callback argument was captured");
            }
            return this.captured;
        }
    }

    /**
     * Declares a registry intentionally distinct from the token engine fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {

        /**
         * Ordinary definition token.
         */
        IDENT(KindSpec.token()),
        /**
         * Invalid input token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable registration properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns registration properties.
         *
         * @return immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}
