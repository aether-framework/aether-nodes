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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed derivation and mark bounds on a deliberately small Java stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTableDeepTest {

    /**
     * Structural derivation and mark-chain limit specified by the public contract.
     */
    private static final int LIMIT = 65_536;

    /**
     * Number of leaves in the shallow derivation fan-out fixture.
     */
    private static final int FANOUT_LEAVES = 1 << 14;

    @Test
    @DisplayName("a cold shallow fan-out derives every reachable unit-segment entry")
    void derivesAllReachableEntriesAcrossShallowFanOut() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "x"), "body", null);
        final List<SourceUnit> leaves = new ArrayList<>(FANOUT_LEAVES);
        for (int leaf = 0; leaf < FANOUT_LEAVES; leaf++) {
            leaves.add(sources.beginExpansion(root.span(), "fanout-leaf-" + leaf, ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.DEF_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .finish());
        }
        final List<List<SourceUnit>> levels = new ArrayList<>();
        levels.add(leaves);
        while (levels.getLast().size() > 1) {
            final int depth = levels.size() - 1;
            final List<SourceUnit> previous = levels.getLast();
            final List<SourceUnit> next = new ArrayList<>(previous.size() / 2);
            for (int index = 0; index < previous.size(); index += 2) {
                final SourceUnit left = previous.get(index);
                final SourceUnit right = previous.get(index + 1);
                next.add(sources.beginExpansion(
                                right.span(),
                                "fanout-" + depth + '-' + index,
                                ExpansionKind.FUNCTION_MACRO)
                        .hygiene(HygieneMode.MIXED_SITE)
                        .appendCopied(left.span(), SegmentRole.DEFINITION)
                        .finish());
            }
            levels.add(next);
        }
        final SourceUnit top = levels.getLast().getFirst();
        final HygieneTable table = HygieneTable.create(sources);

        final int context = table.contextOf(top.id(), 0);

        assertAll(
                () -> assertThat(context).isNotEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.toString()).endsWith(", derived=" + (FANOUT_LEAVES * 2 - 1) + ']'),
                () -> assertThat(table.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("structural depth at the limit succeeds and one level over reports AN0470 after memo warming")
    void enforcesStructuralDepthIndependentlyOfMemoWarmth() throws InterruptedException {
        runOnSmallStack(() -> {
            final SourceMap sources = SourceMap.create();
            final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
            final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "x"), "body", null);
            final SourceUnit bottom = sources.beginExpansion(root.span(), "bottom", ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.DEF_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .finish();
            SourceUnit current = bottom;
            SourceUnit atLimit = null;
            for (int link = 1; link <= LIMIT; link++) {
                current = sources.beginExpansion(root.span(), "pass-" + link, ExpansionKind.FUNCTION_MACRO)
                        .hygiene(HygieneMode.DEF_SITE)
                        .appendCopied(current.span(), SegmentRole.ARGUMENT)
                        .finish();
                if (link == LIMIT - 1) {
                    atLimit = current;
                }
            }
            final SourceUnit accepted = Objects.requireNonNull(atLimit, "atLimit");
            final SourceUnit refused = current;
            final HygieneTable table = HygieneTable.create(sources);

            final int acceptedContext = table.contextOf(accepted.id(), 0);
            final int refusedContext = table.contextOf(refused.id(), 0);
            final List<Diagnostic> diagnostics = table.diagnostics();
            final Diagnostic diagnostic = diagnostics.getFirst();

            assertAll(
                    () -> assertThat(table.marks(acceptedContext)).containsExactly(
                            new HygieneTable.Mark(bottom.id(), Transparency.OPAQUE)),
                    () -> assertThat(refusedContext).isEqualTo(SyntaxContext.ROOT),
                    () -> assertThat(diagnostics).hasSize(1),
                    () -> assertThat(diagnostic.code()).isSameAs(PreprocessCodes.HYGIENE_DERIVATION_EXCEEDED),
                    () -> assertThat(diagnostic.severity()).isSameAs(Severity.BUG),
                    () -> assertThat(diagnostic.message().toPlainString())
                            .isEqualTo("syntax context derivation exceeded 65536 steps"),
                    () -> assertThat(diagnostic.anchorSpan()).isEqualTo(Span.empty(refused.id(), 0)),
                    () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                            .containsExactly("further derivations that exceed the limit are not reported"));
        });
    }

    @Test
    @DisplayName("cold depth refusal is order-independent and opaque marks do not derive their call site")
    void rejectsColdStructuralDepthAndSkipsOpaqueCallSiteDerivation() throws InterruptedException {
        runOnSmallStack(() -> {
            final SourceMap sources = SourceMap.create();
            final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
            final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "x"), "body", null);
            final SourceUnit bottom = sources.beginExpansion(root.span(), "bottom", ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.DEF_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .finish();
            SourceUnit current = bottom;
            SourceUnit atLimit = null;
            for (int link = 1; link <= LIMIT; link++) {
                current = sources.beginExpansion(root.span(), "cold-pass-" + link, ExpansionKind.FUNCTION_MACRO)
                        .hygiene(HygieneMode.DEF_SITE)
                        .appendCopied(current.span(), SegmentRole.ARGUMENT)
                        .finish();
                if (link == LIMIT - 1) {
                    atLimit = current;
                }
            }
            final SourceUnit accepted = Objects.requireNonNull(atLimit, "atLimit");
            final SourceUnit refused = current;
            final SourceUnit opaque = sources.beginExpansion(
                            refused.span(),
                            "opaque-call-site",
                            ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.DEF_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .finish();
            final HygieneTable table = HygieneTable.create(sources);

            final int opaqueContext = table.applyMark(SyntaxContext.ROOT, opaque.id(), Transparency.OPAQUE);
            assertAll(
                    () -> assertThat(table.marks(opaqueContext)).containsExactly(
                            new HygieneTable.Mark(opaque.id(), Transparency.OPAQUE)),
                    () -> assertThat(table.diagnostics()).isEmpty());

            final int refusedContext = table.contextOf(refused.id(), 0);
            final int acceptedContext = table.contextOf(accepted.id(), 0);
            final List<Diagnostic> diagnostics = table.diagnostics();
            final Diagnostic diagnostic = diagnostics.getFirst();

            assertAll(
                    () -> assertThat(refusedContext).isEqualTo(SyntaxContext.ROOT),
                    () -> assertThat(diagnostics).hasSize(1),
                    () -> assertThat(diagnostic.code()).isSameAs(PreprocessCodes.HYGIENE_DERIVATION_EXCEEDED),
                    () -> assertThat(diagnostic.severity()).isSameAs(Severity.BUG),
                    () -> assertThat(diagnostic.message().toPlainString())
                            .isEqualTo("syntax context derivation exceeded 65536 steps"),
                    () -> assertThat(diagnostic.anchorSpan()).isEqualTo(Span.empty(refused.id(), 0)),
                    () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                            .containsExactly("further derivations that exceed the limit are not reported"),
                    () -> assertThat(table.marks(acceptedContext)).containsExactly(
                            new HygieneTable.Mark(bottom.id(), Transparency.OPAQUE)));
        });
    }

    @Test
    @DisplayName("transplantation at level fifteen stays bounded and level sixteen reports a mark refusal")
    void boundsExponentialMarkTransplantation() throws InterruptedException {
        runOnSmallStack(() -> {
            final SourceMap sources = SourceMap.create();
            final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
            final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "x"), "body", null);
            SourceUnit current = sources.beginExpansion(root.span(), "v0", ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.DEF_SITE)
                    .appendCopied(body.span(), SegmentRole.DEFINITION)
                    .finish();
            for (int level = 1; level <= 15; level++) {
                final SourceUnit previous = current;
                current = sources.beginExpansion(previous.span(), "v" + level, ExpansionKind.FUNCTION_MACRO)
                        .hygiene(HygieneMode.MIXED_SITE)
                        .appendCopied(previous.span(), SegmentRole.DEFINITION)
                        .finish();
            }
            final SourceUnit accepted = current;
            final SourceUnit refused = sources.beginExpansion(accepted.span(), "v16", ExpansionKind.FUNCTION_MACRO)
                    .hygiene(HygieneMode.MIXED_SITE)
                    .appendCopied(accepted.span(), SegmentRole.DEFINITION)
                    .finish();
            final HygieneTable table = HygieneTable.create(sources);

            final int acceptedContext = table.contextOf(accepted.id(), 0);
            final int refusedContext = table.contextOf(refused.id(), 0);
            final Diagnostic diagnostic = table.diagnostics().getFirst();

            assertAll(
                    () -> assertThat(table.marks(acceptedContext)).hasSize(32_783),
                    () -> assertThat(refusedContext).isEqualTo(SyntaxContext.ROOT),
                    () -> assertThat(diagnostic.code()).isSameAs(PreprocessCodes.HYGIENE_DERIVATION_EXCEEDED),
                    () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                            .containsExactly(
                                    "a syntax context would carry more than 65536 marks",
                                    "further derivations that exceed the limit are not reported"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> table.applyMark(
                                    acceptedContext,
                                    refused.id(),
                                    Transparency.SEMI_OPAQUE))
                            .withMessageContaining("65536"));
        });
    }

    @Test
    @DisplayName("mark application accepts exactly 65536 marks across every guard branch")
    void acceptsExactMarkLimitAndRejectsOneMore() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "d"), "body", null);
        final HygieneTable table = HygieneTable.create(sources);
        int base = SyntaxContext.ROOT;
        for (int mark = 0; mark < LIMIT - 1; mark++) {
            final SourceUnit expansion = sources.beginExpansion(
                            root.span(), "opaque-" + mark, ExpansionKind.FUNCTION_MACRO)
                    .finish();
            base = table.applyMark(base, expansion.id(), Transparency.OPAQUE);
        }
        final int nearLimit = base;
        final SourceUnit opaqueAtLimit = sources.beginExpansion(
                        root.span(), "opaque-at-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final int opaqueContext = table.applyMark(nearLimit, opaqueAtLimit.id(), Transparency.OPAQUE);
        final SourceUnit opaqueOverLimit = sources.beginExpansion(
                        root.span(), "opaque-over-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();

        final SourceUnit rootCallAtLimit = sources.beginExpansion(
                        root.span(), "root-call-at-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final int rootCallContext = table.applyMark(nearLimit, rootCallAtLimit.id(), Transparency.SEMI_OPAQUE);
        final SourceUnit rootCallOverLimit = sources.beginExpansion(
                        root.span(), "root-call-over-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();

        final SourceUnit callSite = sources.beginExpansion(root.span(), "call-site", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit transplantAtLimit = sources.beginExpansion(
                        callSite.span(), "transplant-at-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final int transplantContext = table.applyMark(
                table.parent(nearLimit), transplantAtLimit.id(), Transparency.SEMI_OPAQUE);
        final SourceUnit transplantOverLimit = sources.beginExpansion(
                        callSite.span(), "transplant-over-limit", ExpansionKind.FUNCTION_MACRO)
                .finish();

        assertAll(
                () -> assertThat(table.marks(opaqueContext)).hasSize(LIMIT),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(opaqueContext, opaqueOverLimit.id(), Transparency.OPAQUE))
                        .withMessageContaining("65536"),
                () -> assertThat(table.marks(rootCallContext)).hasSize(LIMIT),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(
                                rootCallContext, rootCallOverLimit.id(), Transparency.SEMI_OPAQUE))
                        .withMessageContaining("65536"),
                () -> assertThat(table.marks(transplantContext)).hasSize(LIMIT),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(
                                nearLimit, transplantOverLimit.id(), Transparency.SEMI_OPAQUE))
                        .withMessageContaining("65536"));
    }

    /**
     * Runs assertions on a small-stack thread and propagates the first failure.
     *
     * @param task the bounded assertion task
     * @throws InterruptedException if the test thread is interrupted while joining
     */
    private static void runOnSmallStack(@NotNull final Runnable task) throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                task.run();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "hygiene-deep-test", 256L * 1_024L);
        thread.setDaemon(true);
        thread.start();
        thread.join(10_000L);
        assertThat(thread.isAlive()).as("small-stack hygiene test completed within ten seconds").isFalse();
        if (failure.get() != null) {
            throw new AssertionError("small-stack hygiene test failed", failure.get());
        }
    }
}
