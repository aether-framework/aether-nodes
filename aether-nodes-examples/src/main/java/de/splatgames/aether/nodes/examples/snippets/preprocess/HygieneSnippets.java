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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.examples.minic.MiniCFrontEnd;
import de.splatgames.aether.nodes.examples.minic.MiniScopeGraph;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.hygiene.HygienePolicy;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Supplies complete examples for syntax-context derivation and mixed-site policy normalization.
 *
 * <h2>Thread safety</h2>
 * The container has no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HygieneTable
 * @see HygienePolicy
 */
public final class HygieneSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private HygieneSnippets() {
    }

    /**
     * Derives contexts for definition and argument segments of one expansion.
     *
     * @return the definition marks followed by whether the argument is root
     */
    @NotNull
    public static String hygieneTableContextOf() {
        // @formatter:off
        // @start region="hygieneTableContextOf"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<swap>", "tmp = "), "body of swap", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
                .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int written = table.contextOf(expansion.id(), 0);
        final int passed = table.contextOf(expansion.id(), 6);
        return table.marks(written) + " " + (passed == SyntaxContext.ROOT);
        // @end
        // @formatter:on
    }

    /**
     * Derives contexts for definition and argument segments of one expansion.
     *
     * <p>Shows the same context lookup as {@link #hygieneTableContextOf()} with synthetic-unit creation wrapped.
     *
     * @return the definition marks followed by whether the argument is root
     */
    @NotNull
    public static String hygieneContextOf() {
        // @formatter:off
        // @start region="hygieneContextOf"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
        final SourceUnit body = sources.addSynthetic(
                SourceText.of("<swap>", "tmp = "), "body of swap", null);
        final SourceUnit expansion = sources.beginExpansion(
                        root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
                .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int written = table.contextOf(expansion.id(), 0);
        final int passed = table.contextOf(expansion.id(), 6);
        return table.marks(written) + " " + (passed == SyntaxContext.ROOT);
        // @end
        // @formatter:on
    }

    /**
     * Normalizes one mixed-site context in local and item namespaces.
     *
     * @return whether the local remains hygienic and the item resolves at root
     */
    @NotNull
    public static String hygienePolicyMixedSite() {
        // @formatter:off
        // @start region="hygienePolicyMixedSite"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<swap>", "tmp = "), "body of swap", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
                .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int written = table.contextOf(expansion.id(), 0);
        final Hygiene hygiene = HygienePolicy.mixedSite(table, namespace -> namespace == Namespace.LOCAL);
        return (hygiene.normalize(written, Namespace.LOCAL) != SyntaxContext.ROOT) + " "
                + (hygiene.normalize(written, Namespace.ITEM) == SyntaxContext.ROOT);
        // @end
        // @formatter:on
    }

    /**
     * Normalizes one mixed-site context in local and item namespaces.
     *
     * <p>Shows the same policy as {@link #hygienePolicyMixedSite()} with expansion creation wrapped.
     *
     * @return whether the local remains hygienic and the item resolves at root
     */
    @NotNull
    public static String hygieneMixedSite() {
        // @formatter:off
        // @start region="hygieneMixedSite"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
        final SourceUnit body = sources.addSynthetic(
                SourceText.of("<swap>", "tmp = "), "body of swap", null);
        final SourceUnit expansion = sources.beginExpansion(
                        root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
                .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int written = table.contextOf(expansion.id(), 0);
        final Hygiene hygiene = HygienePolicy.mixedSite(table, namespace -> namespace == Namespace.LOCAL);
        return (hygiene.normalize(written, Namespace.LOCAL) != SyntaxContext.ROOT) + " "
                + (hygiene.normalize(written, Namespace.ITEM) == SyntaxContext.ROOT);
        // @end
        // @formatter:on
    }

    /**
     * Resolves the first copied {@code tmp} reference in the MiniC swap macro.
     *
     * @param frontEnd front end selecting declarative-macro hygiene
     * @return start offset of the resolved declaration
     * @throws NullPointerException if {@code frontEnd} is {@code null}
     * @throws IllegalStateException if the copied reference is unresolved
     */
    public static int miniCHygienicResolution(@NotNull final MiniCFrontEnd frontEnd) {
        Objects.requireNonNull(frontEnd, "frontEnd");
        // @formatter:off
        // @start region="miniCHygienicResolution"
        final String header = "#define SWAP(a, b) { int tmp = a; a = b; b = tmp; }\n";
        final String source = """
                #include "swap.h"
                int tmp = 1;
                int main(int x) {
                  SWAP(tmp, x)
                  return tmp;
                }
                """;
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.c", source), ResourceId.parse("mem:/main.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = frontEnd.parse(PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of("/swap.h", header))));
        final HygieneTable table = HygieneTable.create(sources);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        return graph.bindings().stream()
                .filter(binding -> sources.text(binding.reference()).equals("tmp"))
                .map(MiniScopeGraph.Binding::target)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("the copied tmp reference is unresolved"))
                .span()
                .start();
        // @end
        // @formatter:on
    }

    /**
     * Defines the local and item namespaces used by the policy example.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Namespace {
        /**
         * Local bindings resolved with semi-opaque normalization.
         */
        LOCAL,
        /**
         * Item bindings resolved with opaque normalization.
         */
        ITEM
    }
}
