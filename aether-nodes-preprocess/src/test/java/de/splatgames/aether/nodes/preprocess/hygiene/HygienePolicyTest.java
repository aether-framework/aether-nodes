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

import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies mark-based and mixed-site hygiene policies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygienePolicyTest {

    @Test
    @DisplayName("root normalizes to root for every namespace without invoking policy selection")
    void rootShortCircuitsPolicySelection() {
        final HygieneTable table = HygieneTable.create(SourceMap.create());
        final HygienePolicy policy = HygienePolicy.marks(table, namespace -> {
            throw new AssertionError("root consulted namespace policy");
        });

        assertAll(
                () -> assertThat(policy.normalize(SyntaxContext.ROOT, Namespace.LOCAL))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(policy.normalize(SyntaxContext.ROOT, "item"))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(policy.normalize(SyntaxContext.ROOT, new Object()))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> policy.normalize(SyntaxContext.ROOT, null))
                        .withMessage("namespace"));
    }

    @Test
    @DisplayName("marks applies every normalization and invokes the selector once")
    void appliesEveryMarkNormalization() {
        final Fixture fixture = fixture();
        final AtomicInteger calls = new AtomicInteger();
        final HygienePolicy ignore = HygienePolicy.marks(fixture.table(), namespace -> {
            calls.incrementAndGet();
            return ContextNormalization.IGNORE;
        });
        final HygienePolicy exact = HygienePolicy.marks(
                fixture.table(),
                namespace -> ContextNormalization.EXACT);
        final HygienePolicy opaque = HygienePolicy.marks(
                fixture.table(),
                namespace -> ContextNormalization.OPAQUE);
        final HygienePolicy semi = HygienePolicy.marks(
                fixture.table(),
                namespace -> ContextNormalization.SEMI_OPAQUE);

        assertAll(
                () -> assertThat(ignore.normalize(fixture.context(), Namespace.LOCAL))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(calls).hasValue(1),
                () -> assertThat(exact.normalize(fixture.context(), Namespace.LOCAL))
                        .isEqualTo(fixture.context()),
                () -> assertThat(opaque.normalize(fixture.context(), Namespace.LOCAL))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(semi.normalize(fixture.context(), Namespace.LOCAL))
                        .isEqualTo(fixture.context()));
    }

    @Test
    @DisplayName("unknown context integers remain distinct except under ignore normalization")
    void acceptsUnknownContexts() {
        final HygieneTable table = HygieneTable.create(SourceMap.create());
        final HygienePolicy ignore = HygienePolicy.marks(table, namespace -> ContextNormalization.IGNORE);
        final HygienePolicy exact = HygienePolicy.marks(table, namespace -> ContextNormalization.EXACT);
        final HygienePolicy opaque = HygienePolicy.marks(table, namespace -> ContextNormalization.OPAQUE);
        final HygienePolicy semi = HygienePolicy.marks(table, namespace -> ContextNormalization.SEMI_OPAQUE);

        assertAll(
                () -> assertThat(ignore.normalize(-1, Namespace.LOCAL)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(ignore.normalize(table.size(), Namespace.LOCAL)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(exact.normalize(-1, Namespace.LOCAL)).isEqualTo(-1),
                () -> assertThat(exact.normalize(table.size(), Namespace.LOCAL)).isEqualTo(table.size()),
                () -> assertThat(opaque.normalize(-1, Namespace.LOCAL)).isEqualTo(-1),
                () -> assertThat(opaque.normalize(table.size(), Namespace.LOCAL)).isEqualTo(table.size()),
                () -> assertThat(semi.normalize(-1, Namespace.LOCAL)).isEqualTo(-1),
                () -> assertThat(semi.normalize(table.size(), Namespace.LOCAL)).isEqualTo(table.size()));
    }

    @Test
    @DisplayName("mixedSite routes local namespaces to semi-opaque and items to opaque")
    void routesMixedSiteNamespaces() {
        final Fixture fixture = fixture();
        final HygienePolicy policy = HygienePolicy.mixedSite(
                fixture.table(),
                namespace -> namespace == Namespace.LOCAL);

        assertAll(
                () -> assertThat(policy.normalize(fixture.context(), Namespace.LOCAL))
                        .isEqualTo(fixture.context()),
                () -> assertThat(policy.normalize(fixture.context(), Namespace.ITEM))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(policy).isInstanceOf(Hygiene.class),
                () -> assertThat(policy).isNotSameAs(Hygiene.NONE),
                () -> assertThat(policy.toString()).isEqualTo("HygienePolicy.mixedSite"));
    }

    @Test
    @DisplayName("factory policies are distinct and direct lambdas remain valid implementations")
    void keepsFunctionalInterfaceAndIdentitySemantics() {
        final HygieneTable table = HygieneTable.create(SourceMap.create());
        final HygienePolicy first = HygienePolicy.marks(table, namespace -> ContextNormalization.EXACT);
        final HygienePolicy second = HygienePolicy.marks(table, namespace -> ContextNormalization.EXACT);
        final HygienePolicy lambda = (context, namespace) -> context;

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isNotSameAs(Hygiene.NONE),
                () -> assertThat(first.toString()).isEqualTo("HygienePolicy.marks"),
                () -> assertThat(lambda.normalize(17, Namespace.ITEM)).isEqualTo(17));
    }

    @Test
    @DisplayName("factories, namespace arguments, and null selector results are rejected")
    void rejectsNullContracts() {
        final HygieneTable table = HygieneTable.create(SourceMap.create());
        final HygienePolicy returnsNull = HygienePolicy.marks(table, namespace -> null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HygienePolicy.marks(null, namespace -> ContextNormalization.EXACT))
                        .withMessage("table"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HygienePolicy.marks(table, null))
                        .withMessage("perNamespace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HygienePolicy.mixedSite(null, namespace -> true))
                        .withMessage("table"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> HygienePolicy.mixedSite(table, null))
                        .withMessage("definitionSiteNamespaces"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> returnsNull.normalize(1, Namespace.LOCAL))
                        .withMessage("perNamespace returned null for LOCAL"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> returnsNull.normalize(1, null))
                        .withMessage("namespace"));
    }

    /**
     * Builds one semi-opaque definition context.
     *
     * @return the table and derived context
     */
    @NotNull
    private static Fixture fixture() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "y"), "body", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "m", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        return new Fixture(table, table.contextOf(expansion.id(), 0));
    }

    /**
     * Holds a policy test context.
     *
     * @param table the owning hygiene table
     * @param context the semi-opaque context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull HygieneTable table, int context) {
    }

    /**
     * Names the two resolver namespaces used by policy tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Namespace {
        /**
         * Local variables and labels.
         */
        LOCAL,
        /**
         * Global items.
         */
        ITEM
    }
}
