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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies procedural invocation shapes, callback views, re-entry, and output contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProceduralMacroEngineTest {

    @Test
    @DisplayName("ordinary procedural output remains painted with the invoked macro name")
    void paintsOrdinaryProceduralOutput() {
        final ProceduralMacro recursive = ProceduralMacro.objectLike("R", (invocation, out) -> {
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "x");
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "R");
            return MacroResult.expanded();
        });

        final Run run = run(engine(List.of(recursive)), "R ;", MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("x R ;"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("procedural shapes collect object, parenthesized, delimited, and introduced invocations")
    void collectsEveryInvocationShape() {
        final ArrayList<Integer> counts = new ArrayList<>();
        final ProceduralMacro object = ProceduralMacro.objectLike("OBJ", (invocation, out) -> {
            counts.add(invocation.argumentCount());
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), "7");
            return MacroResult.expanded();
        });
        final ProceduralMacro parenthesized = macro(
                "P", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    counts.add(invocation.argumentCount());
                    for (int index = 0; index < invocation.argumentCount(); index++) {
                        out.copy(invocation.argument(index), SegmentRole.ARGUMENT);
                    }
                    return MacroResult.expanded();
                });
        final ProceduralMacro delimited = macro(
                "D", InvocationShape.DELIMITED, MiniCpp.KINDS.kind(MiniCpp.Kind.BANG),
                (invocation, out) -> {
                    counts.add(invocation.argumentCount());
                    out.copy(invocation.argument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final Run run = run(engine(List.of(object, parenthesized, delimited)),
                "OBJ P() P(a,b) D![x,y] D!{z} D(q)", MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(run.output()))
                        .isEqualTo("7 a b x , y z D ( q )"),
                () -> assertThat(counts).containsExactly(0, 0, 2, 1, 1),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("raw, expanded, and context expansion retain defined operands only when requested")
    void expandsArgumentsAndProtectsDefinedExpressions() {
        final ProceduralMacro expanded = macro(
                "EA", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final ProceduralMacro protectedExpansion = macro(
                "PROTECT", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.context().expand(invocation.argument(0), true), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final ProceduralMacro ordinaryExpansion = macro(
                "OPEN", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.context().expand(invocation.argument(0), false), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final MacroTable table = MiniCpp.table("X Y", "Y z");
        final Run run = run(engine(List.of(expanded, protectedExpansion, ordinaryExpansion)),
                "EA(X) PROTECT(defined X X) OPEN(defined X X)", table);

        assertAll(
                () -> assertThat(spellings(run.output()))
                        .isEqualTo("z defined X z defined z z"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("copying an expanded callback argument counts only its emitted result")
    void countsExpandedArgumentCopyOnce() {
        final ProceduralMacro macro = macro(
                "M", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final TokenPreprocessor processor = engine(
                List.of(macro), PreprocessLimits.defaults().withMaxOutputPerInvocation(4),
                OverflowAction.ABORT, ProvenanceDetail.FULL);
        final Run run = run(processor, "M(a b c)", MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("a b c"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("procedural copies preserve only source-adjacent gaps")
    void copiesOnlyPhysicallyAdjacentRowsIntoExpansionUnits() {
        final ProceduralMacro copy = macro(
                "PC", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final Run full = run(engine(List.of(copy)), "PC(a E b) z", MiniCpp.table("E"));
        final Run flattened = run(engine(
                List.of(copy), PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.FLATTENED),
                "PC(a E b) z", MiniCpp.table("E"));
        final TokenBuffer fullBuffer = full.output().toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final TokenBuffer flattenedBuffer = flattened.output().toTokenBuffer(
                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));

        assertAll(
                () -> assertThat(fullBuffer.unit().text().asString()).isEqualTo("a b z"),
                () -> assertThat(flattenedBuffer.unit().text().asString()).isEqualTo("a b z"));
    }

    @Test
    @DisplayName("a callback re-entry contributes both active-scan and re-entry depth")
    void countsCallbackReentryAtBothDepthTerms() {
        final ProceduralMacro macro = macro(
                "M", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxExpansionDepth(4);
        final MacroTable table = MiniCpp.table("ID(x) x", "A B", "B C", "C done");
        final Run declarative = run(engine(List.of(), limits, OverflowAction.ABORT, ProvenanceDetail.FULL),
                "ID(A)", table);
        final Run reentrant = run(engine(List.of(macro), limits, OverflowAction.ABORT, ProvenanceDetail.FULL),
                "M(A)", table);

        assertAll(
                () -> assertThat(spellings(declarative.output())).isEqualTo("done"),
                () -> assertThat(MiniCpp.codes(declarative.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(reentrant.diagnostics())).containsExactly("AN0483"));
    }

    @Test
    @DisplayName("callback argument spans tolerate reduced-detail reordered source locations")
    void preservesCallbackArgumentSpansAcrossDetailModes() {
        final ProceduralMacro parenthesized = macro(
                "P", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    invocation.argument(0).span();
                    invocation.expandedArgument(0).span();
                    out.copy(invocation.argument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final MacroTable table = MiniCpp.table("SW(x,y) P(y x)");
        final Run flattened = run(engine(
                List.of(parenthesized), PreprocessLimits.defaults(), OverflowAction.ABORT,
                ProvenanceDetail.FLATTENED), "SW(a,b)", table);
        final Run none = run(engine(
                List.of(parenthesized), PreprocessLimits.defaults(), OverflowAction.ABORT,
                ProvenanceDetail.NONE), "SW(a,b)", table);

        assertAll(
                () -> assertThat(spellings(flattened.output())).isEqualTo("b a"),
                () -> assertThat(spellings(none.output())).isEqualTo("b a"),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(none.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("callback macro scope changes are visible to later input and the final snapshot")
    void mutatesTheSessionMacroScope() {
        final ProceduralMacro define = macro(
                "DEF", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    invocation.context().macros().define(ObjectMacro.of("A", invocation.argument(0)));
                    return MacroResult.expanded();
                });
        final ProceduralMacro undefine = ProceduralMacro.objectLike("UNDEF", (invocation, out) -> {
            invocation.context().macros().undefine("A");
            return MacroResult.expanded();
        });
        final Run run = run(engine(List.of(define, undefine)),
                "DEF(new) A UNDEF A", MiniCpp.table("A old"));

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("new A"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0440"),
                () -> assertThat(run.output().macros().find("A")).isNull());
    }

    @Test
    @DisplayName("callback definitions convert source-map limits into a stopped run")
    void convertsCallbackDefinitionSourceLimits() {
        final TokenSlice foreign = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);
        final ProceduralMacro define = ProceduralMacro.objectLike("D", (invocation, out) -> {
            invocation.context().macros().define(ObjectMacro.of("X", foreign));
            return MacroResult.expanded();
        });
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "D X"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TokenPreprocessor processor = engine(List.of(define));

        assertThatCode(() -> processor.run(PreprocessRequest.of(root, diagnostics), MacroTable.empty()))
                .doesNotThrowAnyException();
        assertThat(MiniCpp.codes(diagnostics)).containsExactly("AN0010");
    }

    @Test
    @DisplayName("failed, null, and throwing callbacks obey result and recovery contracts")
    void handlesCallbackResultsAndExceptions() {
        final ProceduralMacro failed = ProceduralMacro.objectLike("FAIL", (invocation, out) -> {
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "discarded");
            return new MacroResult.Failed(invocation.context().diagnostics().error(
                    PreprocessCodes.STRINGIZE_FAILED, invocation.callSite(),
                    de.splatgames.aether.nodes.diagnostic.message.Arg.code("name", invocation.name())));
        });
        final ProceduralMacro nullResult = ProceduralMacro.objectLike(
                "NULL", (invocation, out) -> null);
        final IllegalArgumentException failure = new IllegalArgumentException("callback failure");
        final AtomicBoolean first = new AtomicBoolean(true);
        final ProceduralMacro flaky = ProceduralMacro.objectLike("FLAKY", (invocation, out) -> {
            if (first.getAndSet(false)) {
                throw failure;
            }
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "ok");
            return MacroResult.expanded();
        });
        final TokenPreprocessor engine = engine(List.of(failed, nullResult, flaky));
        final Run failedRun = run(engine, "FAIL tail", MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(failedRun.output())).isEqualTo("FAIL tail"),
                () -> assertThat(failedRun.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()),
                () -> assertThat(MiniCpp.codes(failedRun.diagnostics())).containsExactly("AN0450"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> run(engine, "NULL", MacroTable.empty())).withMessage("result"),
                () -> assertThatThrownBy(() -> run(engine, "FLAKY", MacroTable.empty()))
                        .isSameAs(failure),
                () -> assertThat(spellings(run(engine, "FLAKY", MacroTable.empty()).output()))
                        .isEqualTo("ok"));
    }

    @Test
    @DisplayName("callback views and all returned service subviews expire together")
    void invalidatesCallbackViews() {
        final AtomicReference<MacroInvocation> invocationRef = new AtomicReference<>();
        final AtomicReference<TokenEmitter> emitterRef = new AtomicReference<>();
        final AtomicReference<TokenDirectiveContext> contextRef = new AtomicReference<>();
        final AtomicReference<MacroScope> scopeRef = new AtomicReference<>();
        final ProceduralMacro capture = ProceduralMacro.objectLike("CAPTURE", (invocation, out) -> {
            invocationRef.set(invocation);
            emitterRef.set(out);
            contextRef.set(invocation.context());
            scopeRef.set(invocation.context().macros());
            return MacroResult.expanded();
        });
        run(engine(List.of(capture)), "CAPTURE", MacroTable.empty());

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(invocationRef.get()::name),
                () -> assertThatIllegalStateException().isThrownBy(emitterRef.get()::emitted),
                () -> assertThatIllegalStateException().isThrownBy(contextRef.get()::vocabulary),
                () -> assertThatIllegalStateException().isThrownBy(() -> scopeRef.get().find("A")),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> contextRef.get().conditionals().depth()),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> contextRef.get().includes().options()));
    }

    @Test
    @DisplayName("caught nested callback exceptions restore frames and tasks for later invocations")
    void restoresStateAfterCaughtNestedException() {
        final AtomicInteger calls = new AtomicInteger();
        final ProceduralMacro nested = ProceduralMacro.objectLike("B", (invocation, out) -> {
            if (calls.getAndIncrement() == 0) {
                throw new IllegalStateException("nested");
            }
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "ok");
            return MacroResult.expanded();
        });
        final ProceduralMacro catcher = macro(
                "A", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    try {
                        invocation.context().expand(invocation.argument(0), false);
                    } catch (final IllegalStateException expected) {
                        out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "caught");
                    }
                    return MacroResult.expanded();
                });
        final Run run = run(engine(List.of(catcher, nested)), "A(B) B", MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("caught ok"),
                () -> assertThat(calls).hasValue(2),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("swallowed callback output overflow remains sticky and recovers once")
    void keepsCallbackOverflowSticky() {
        final AtomicInteger caught = new AtomicInteger();
        final ProceduralMacro bomb = ProceduralMacro.objectLike("BOMB", (invocation, out) -> {
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "a");
            try {
                out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "b");
            } catch (final RuntimeException expected) {
                caught.incrementAndGet();
            }
            try {
                out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "c");
            } catch (final RuntimeException expected) {
                caught.incrementAndGet();
            }
            return MacroResult.expanded();
        });
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(1)
                .withMaxOutputTokens(20);
        final Run run = run(engine(List.of(bomb), limits, OverflowAction.CONTINUE),
                "BOMB tail", MacroTable.empty());

        assertAll(
                () -> assertThat(caught).hasValue(2),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(spellings(run.output())).isEqualTo("BOMB tail"),
                () -> assertThat(run.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("expanded arguments report and recover at the finite callback re-entry limit")
    void limitsCallbackReentry() {
        final ProceduralMacro recursive = macro(
                "R", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    out.copy(invocation.expandedArgument(0), SegmentRole.ARGUMENT);
                    return MacroResult.expanded();
                });
        final StringBuilder source = new StringBuilder();
        for (int index = 0; index < 65; index++) {
            source.append("R(");
        }
        source.append('x');
        for (int index = 0; index < 65; index++) {
            source.append(')');
        }
        final Run run = run(engine(
                List.of(recursive), PreprocessLimits.defaults(), OverflowAction.CONTINUE),
                source.toString(), MacroTable.empty());

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("x"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0483"));
    }

    @Test
    @DisplayName("callback position and context services reflect the invocation location")
    void exposesPositionAndContextServices() {
        final ArrayList<String> names = new ArrayList<>();
        final ProceduralMacro line = ProceduralMacro.objectLike("LINE", (invocation, out) -> {
            names.add(invocation.presumedName());
            final String spelling = Integer.toString(invocation.presumedLine());
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), spelling);
            return MacroResult.expanded();
        });
        final ProceduralMacro services = ProceduralMacro.objectLike("SERVICES", (invocation, out) -> {
            final TokenDirectiveContext context = invocation.context();
            final SourceUnit unit = context.currentUnit();
            final DirectiveLine syntheticLine = DirectiveLine.of(
                    unit, invocation.nameSpan(), invocation.nameSpan());
            assertAll(
                    () -> assertThat(context.vocabulary()).isSameAs(MiniCpp.VOCABULARY),
                    () -> assertThat(context.sources()).isSameAs(unit.map()),
                    () -> assertThat(context.conditionals().depth()).isZero(),
                    () -> assertThat(context.conditionals().isActive()).isTrue(),
                    () -> assertThat(context.conditionals().innermostOpener()).isNull(),
                    () -> assertThat(context.includes().options())
                            .isEqualTo(de.splatgames.aether.nodes.preprocess.include.IncludeOptions.textual()),
                    () -> assertThat(context.isDefined("LINE")).isTrue(),
                    () -> assertThat(context.presumedLine(syntheticLine)).isPositive(),
                    () -> assertThatIllegalArgumentException().isThrownBy(
                            () -> context.argumentTokens(syntheticLine)),
                    () -> assertThatIllegalStateException().isThrownBy(
                            () -> context.includes().include(syntheticLine, "x", null)),
                    () -> assertThatIllegalStateException().isThrownBy(
                            () -> context.includes().markOnce()),
                    () -> assertThatIllegalStateException().isThrownBy(
                            () -> context.remapLines(syntheticLine, 1, null)));
            return MacroResult.expanded();
        });
        final Run direct = run(engine(List.of(line, services)),
                "first\nsecond\nLINE SERVICES", MacroTable.empty());
        final Run nested = run(engine(List.of(line)),
                "first\nsecond\nWRAP", MiniCpp.table("WRAP LINE"));

        assertAll(
                () -> assertThat(spellings(direct.output())).isEqualTo("first second 3"),
                () -> assertThat(spellings(nested.output())).isEqualTo("first second 3"),
                () -> assertThat(names).containsExactly("main.c", "main.c"));
    }

    @Test
    @DisplayName("nested callbacks use the reduced-detail group anchor for presumed lines")
    void preservesNestedCallbackPresumedLinesAcrossDetailModes() {
        final ProceduralMacro line = ProceduralMacro.objectLike("LINE", (invocation, out) -> {
            out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), Integer.toString(invocation.presumedLine()));
            return MacroResult.expanded();
        });
        final MacroTable table = MiniCpp.table("L x LINE");
        final String source = "a\nb\nc\nd\nL LINE";
        final Run full = run(engine(
                List.of(line), PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.FULL),
                source, table);
        final Run flattened = run(engine(
                List.of(line), PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.FLATTENED),
                source, table);
        final Run none = run(engine(
                List.of(line), PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.NONE),
                source, table);

        assertAll(
                () -> assertThat(spellings(full.output())).isEqualTo("a b c d x 5 5"),
                () -> assertThat(spellings(flattened.output())).isEqualTo(spellings(full.output())),
                () -> assertThat(spellings(none.output())).isEqualTo(spellings(full.output())),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics()))
                        .isEqualTo(MiniCpp.codes(full.diagnostics())),
                () -> assertThat(MiniCpp.codes(none.diagnostics())).isEqualTo(MiniCpp.codes(full.diagnostics())));
    }

    @Test
    @DisplayName("resolved copies retain callback-selected role and hygiene override under full provenance")
    void recordsResolvedCopyProvenance() {
        final AtomicReference<de.splatgames.aether.nodes.source.Span> resolution = new AtomicReference<>();
        final ProceduralMacro copy = macro(
                "COPY", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    resolution.set(invocation.nameSpan());
                    out.copyResolvedAt(
                            invocation.argument(0), SegmentRole.DEFINITION, invocation.nameSpan());
                    return MacroResult.expanded();
                });
        final Run run = run(engine(List.of(copy)), "COPY(value)", MacroTable.empty());
        final SourceUnit unit = run.output().sources().findUnit(run.output().location(0).unit());
        final SegmentMap segments = Objects.requireNonNull(unit, "unit").segments();
        final int segment = Objects.requireNonNull(segments, "segments").indexAt(
                run.output().location(0).start());

        assertAll(
                () -> assertThat(spellings(run.output())).isEqualTo("value"),
                () -> assertThat(segments.role(segment)).isEqualTo(SegmentRole.DEFINITION),
                () -> assertThat(segments.resolvedAt(segment)).isEqualTo(resolution.get()));
    }

    @Test
    @DisplayName("emitter rejects foreign slices, synthesized roles, and invalid spellings")
    void enforcesEmitterInputContracts() {
        final TokenSlice foreign = TokenSlice.of(MiniCpp.tokens("x"), 0, 1);
        final ProceduralMacro validate = macro(
                "VALIDATE", InvocationShape.PARENTHESIZED, null, (invocation, out) -> {
                    assertThatIllegalArgumentException().isThrownBy(
                            () -> out.copy(foreign, SegmentRole.ARGUMENT));
                    assertThatIllegalArgumentException().isThrownBy(
                            () -> out.copy(invocation.argument(0), SegmentRole.SYNTHESIZED));
                    assertThatIllegalArgumentException().isThrownBy(() -> out.synthesized(
                            MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT), "a b"));
                    assertThatIllegalArgumentException().isThrownBy(() -> out.synthesized(
                            MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE), " "));
                    return MacroResult.expanded();
                });

        final Run run = run(engine(List.of(validate)), "VALIDATE(x)", MacroTable.empty());
        assertThat(spellings(run.output())).isEmpty();
    }

    /**
     * Creates a configured callback macro.
     *
     * @param name macro name
     * @param shape invocation shape
     * @param introducer optional introducer
     * @param body callback body
     * @return callback macro
     */
    @NotNull
    private static ProceduralMacro macro(@NotNull final String name,
            @NotNull final InvocationShape shape,
            @Nullable final SyntaxKind introducer,
            @NotNull final BiFunction<MacroInvocation, TokenEmitter, MacroResult> body) {
        return new CallbackMacro(name, shape, introducer, body);
    }

    /**
     * Creates a complete engine with procedural builtins.
     *
     * @param macros builtins in registration order
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final List<ProceduralMacro> macros) {
        return engine(macros, PreprocessLimits.defaults(), OverflowAction.ABORT);
    }

    /**
     * Creates a complete engine with procedural builtins and limit policy.
     *
     * @param macros builtins in registration order
     * @param limits finite run limits
     * @param overflow overflow action
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final List<ProceduralMacro> macros,
            @NotNull final PreprocessLimits limits,
            @NotNull final OverflowAction overflow) {
        return engine(macros, limits, overflow, ProvenanceDetail.FULL);
    }

    /**
     * Creates a complete engine with procedural builtins, limit policy, and provenance detail.
     *
     * @param macros builtins in registration order
     * @param limits finite run limits
     * @param overflow overflow action
     * @param detail requested provenance detail
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final List<ProceduralMacro> macros,
            @NotNull final PreprocessLimits limits,
            @NotNull final OverflowAction overflow,
            @NotNull final ProvenanceDetail detail) {
        final TokenPreprocessor.Builder builder = TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined")
                .limits(limits)
                .overflow(overflow)
                .detail(detail);
        for (final ProceduralMacro macro : macros) {
            builder.macro(macro);
        }
        return builder.build();
    }

    /**
     * Runs one engine over a fresh source-map lineage.
     *
     * @param engine configured engine
     * @param source root source text
     * @param table predefined macros
     * @return run fixture
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final String source,
            @NotNull final MacroTable table) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        return new Run(diagnostics, engine.run(PreprocessRequest.of(root, diagnostics), table));
    }

    /**
     * Joins non-EOF output spellings.
     *
     * @param tokens output tokens
     * @return normalized spelling sequence
     */
    @NotNull
    private static String spellings(@NotNull final ExpandedTokens tokens) {
        return MiniCpp.spellings(tokens);
    }

    /**
     * Implements a configurable procedural macro for tests.
     *
     * @param name macro name
     * @param shape invocation shape
     * @param introducer optional introducer
     * @param body callback body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CallbackMacro(@NotNull String name,
            @NotNull InvocationShape shape,
            @Nullable SyntaxKind introducer,
            @NotNull BiFunction<MacroInvocation, TokenEmitter, MacroResult> body)
            implements ProceduralMacro {

        /**
         * Validates fixture components.
         */
        private CallbackMacro {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(shape, "shape");
            Objects.requireNonNull(body, "body");
        }

        /**
         * Invokes the captured callback body.
         *
         * @param invocation callback invocation
         * @param out callback emitter
         * @return callback result
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final MacroInvocation invocation,
                @NotNull final TokenEmitter out) {
            return this.body.apply(invocation, out);
        }
    }

    /**
     * Holds one callback-engine run.
     *
     * @param diagnostics request diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics,
            @NotNull ExpandedTokens output) {
    }
}
