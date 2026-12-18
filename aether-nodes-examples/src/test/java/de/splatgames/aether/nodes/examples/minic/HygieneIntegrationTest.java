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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares MiniC hygiene through the lexical {@link Scope} and graph-based resolvers.
 *
 * <p>The private resolver deliberately duplicates the declaration and reference walk used by {@link MiniScopeGraph}.
 * It is a differential oracle between the two independent analysis toolkits. Every lexical scope is fully declared and
 * frozen before lookup, and both tree walks use explicit deques rather than recursion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneIntegrationTest {

    /**
     * Header used by the capture contrast.
     */
    @NotNull
    private static final String SWAP_HEADER =
            "#define SWAP(a, b) { int tmp = a; a = b; b = tmp; }\n";

    /**
     * Root program used by the capture contrast.
     */
    @NotNull
    private static final String SWAP_PROGRAM = """
            #include "swap.h"
            int tmp = 1;
            int main(int x) {
              SWAP(tmp, x)
              return tmp;
            }
            """;

    /**
     * Root of the committed MiniC corpus.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/minic");

    @Test
    @DisplayName("mixed-site swap keeps a copied caller name bound to the global")
    void mixedSiteSwapAvoidsCapture() {
        assertSwapTarget(MiniCFrontEnd.hygienic(), 4);
    }

    @Test
    @DisplayName("unhygienic swap captures a copied caller name with the macro local")
    void unhygienicSwapCaptures() {
        assertSwapTarget(MiniCFrontEnd.c(), 37);
    }

    @Test
    @DisplayName("separate mixed-site expansions do not bind equal local text")
    void distinctMixedSiteExpansionsDoNotBind() {
        final String source = "#define DEFX int x = 1;\n#define USEX x;\nint main(){ DEFX USEX }\n";
        final Diagnostics hygienicDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed hygienic = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "hygienic.c", source, Map.of(), hygienicDiagnostics);
        final Map<Span, Span> hygienicBindings = matchingBindings(hygienic, hygienicDiagnostics);
        final Diagnostics cDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed c = MiniCTesting.parse(
                MiniCFrontEnd.c(), "c.c", source, Map.of(), cDiagnostics);
        final Map<Span, Span> cBindings = matchingBindings(c, cDiagnostics);

        assertNull(onlyTarget(hygienicBindings, "unresolved hygienic USEX"));
        assertNotNull(onlyTarget(cBindings, "resolved C USEX"));
    }

    @Test
    @DisplayName("definition-site items stay isolated while mixed-site and call-site items bind")
    void definitionSiteItemsStayInsideTheirExpansion() {
        final String source = "#define MKFN int helper = 1;\nMKFN\nint v = helper;\n";
        final Diagnostics definitionDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed definitionSite = MiniCTesting.parse(
                MiniCFrontEnd.of(HygieneMode.DEF_SITE),
                "definition.c", source, Map.of(), definitionDiagnostics);
        final Map<Span, Span> definitionBindings = matchingBindings(definitionSite, definitionDiagnostics);
        final Diagnostics mixedDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed mixedSite = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "mixed.c", source, Map.of(), mixedDiagnostics);
        final Map<Span, Span> mixedBindings = matchingBindings(mixedSite, mixedDiagnostics);
        final Diagnostics callDiagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed callSite = MiniCTesting.parse(
                MiniCFrontEnd.of(HygieneMode.CALL_SITE),
                "call.c", source, Map.of(), callDiagnostics);
        final Map<Span, Span> callBindings = matchingBindings(callSite, callDiagnostics);

        assertAll(
                () -> assertNull(onlyTarget(definitionBindings, "definition-site helper")),
                () -> assertNotNull(onlyTarget(mixedBindings, "mixed-site helper")),
                () -> assertNotNull(onlyTarget(callBindings, "call-site helper")));
    }

    @Test
    @DisplayName("nested declarative and pattern macros retain three distinct temporary contexts")
    void mixedMacroNestingKeepsContextsDistinct() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic().withMacros(PatternMacros.table()),
                "nested.c",
                "#define WRAP(a, b) { int tmp = 0; swap!(a, b) }\n"
                        + "int tmp = 1;\nint main(int x) { WRAP(tmp, x) return tmp; }\n",
                Map.of(),
                diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final Set<Integer> contexts = new LinkedHashSet<>();
        for (int index = 0; index < parsed.tokens().size() - 1; index++) {
            if (parsed.tokens().text(index).equals("tmp")) {
                contexts.add(table.contextOf(parsed.tokens(), index));
            }
        }

        assertEquals(3, contexts.size());
        assertTrue(contexts.contains(SyntaxContext.ROOT));
        for (final int context : contexts) {
            if (context != SyntaxContext.ROOT) {
                assertFalse(table.marks(context).isEmpty());
            }
        }
    }

    @Test
    @DisplayName("the lexical and graph resolvers agree across the committed corpus")
    void scopeAndScopeGraphAgree() throws IOException {
        final Map<String, String> headers = MiniCTesting.headers();
        for (final Path input : corpusInputs()) {
            final Diagnostics diagnostics = Diagnostics.create();
            final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                    MiniCFrontEnd.hygienic().withMacros(PatternMacros.table()),
                    input.getFileName().toString(),
                    Files.readString(input, StandardCharsets.UTF_8),
                    headers,
                    diagnostics);
            matchingBindings(parsed, diagnostics);
        }
    }

    @Test
    @DisplayName("assembly tokens and expanded rows derive identical syntax contexts")
    void contextsAgreeBetweenAssemblyAndExpandedRows() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic().withMacros(PatternMacros.table()),
                "contexts.c",
                "#define ID(x) x\nint v = ID(sum!(1, 2));\n",
                Map.of(),
                diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());

        int row = 0;
        for (int index = 0; index < parsed.tokens().size() - 1; index++) {
            if (!parsed.tokens().kind(index).isTrivia()) {
                assertEquals(
                        table.contextOf(parsed.expanded(), row),
                        table.contextOf(parsed.tokens(), index),
                        "context at significant row " + row);
                row++;
            }
        }
        assertEquals(parsed.expanded().size() - 1, row);
    }

    @Test
    @DisplayName("the no-hygiene singleton remains distinct from the MiniC policy")
    void noHygieneIsTheSingleton() {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic(), "main.c", "int x = 1;\n", Map.of(), diagnostics);
        final Hygiene hygiene = MiniCFrontEnd.hygiene(HygieneTable.create(parsed.sources()));

        assertNotSame(Hygiene.NONE, hygiene);
        assertEquals(SyntaxContext.ROOT, hygiene.normalize(SyntaxContext.ROOT, MiniScopeGraph.Ns.LOCAL));
        assertEquals(SyntaxContext.ROOT, hygiene.normalize(SyntaxContext.ROOT, MiniScopeGraph.Ns.ITEM));
        assertEquals(SyntaxContext.ROOT, Hygiene.NONE.normalize(Integer.MAX_VALUE, MiniScopeGraph.Ns.LOCAL));
    }

    /**
     * Parses the swap fixture and checks the copied argument through both resolvers.
     *
     * @param frontEnd front end selecting the define hygiene mode
     * @param targetStart expected declaration start in assembly text
     */
    private static void assertSwapTarget(@NotNull final MiniCFrontEnd frontEnd,
            final int targetStart) {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                frontEnd, "main.c", SWAP_PROGRAM, Map.of("/swap.h", SWAP_HEADER), diagnostics);
        final Map<Span, Span> bindings = matchingBindings(parsed, diagnostics);
        final Span target = bindings.entrySet().stream()
                .filter(entry -> entry.getKey().start() == 43)
                .map(Map.Entry::getValue)
                .findFirst()
                .orElseThrow();

        assertEquals(targetStart, target.start());
        assertEquals(targetStart + 3, target.end());
    }

    /**
     * Runs both resolvers, asserts their complete binding maps and returns the lexical result.
     *
     * @param parsed completed MiniC parse
     * @param diagnostics open collector used by the graph resolver
     * @return source-ordered lexical binding map
     */
    @NotNull
    private static Map<Span, Span> matchingBindings(@NotNull final MiniCFrontEnd.Parsed parsed,
            @NotNull final Diagnostics diagnostics) {
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final Hygiene hygiene = MiniCFrontEnd.hygiene(table);
        final Map<Span, Span> lexical = ScopeResolver.resolve(parsed, table, hygiene);
        final MiniScopeGraph graph = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, hygiene, diagnostics, Cancellation.NONE);
        final LinkedHashMap<Span, Span> graphed = new LinkedHashMap<>();
        for (final MiniScopeGraph.Binding binding : graph.bindings()) {
            graphed.put(binding.reference(), binding.target() == null ? null : binding.target().span());
        }
        assertEquals(graphed, lexical);
        return lexical;
    }

    /**
     * Returns the sole target value, including a present {@code null} target.
     *
     * @param bindings one-reference binding map
     * @param description assertion description
     * @return sole target span, or {@code null}
     */
    @Nullable
    private static Span onlyTarget(@NotNull final Map<Span, Span> bindings,
            @NotNull final String description) {
        assertEquals(1, bindings.size(), description);
        return bindings.values().iterator().next();
    }

    /**
     * Lists all committed MiniC corpus inputs in deterministic path order.
     *
     * @return immutable sorted input paths
     * @throws IOException if the corpus cannot be traversed
     */
    @NotNull
    private static List<Path> corpusInputs() throws IOException {
        try (Stream<Path> paths = Files.walk(CORPUS)) {
            return paths.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".c"))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Resolves one module with the lexical-scope toolkit as an independent differential oracle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScopeResolver {

        /**
         * Prevents construction of the stateless oracle.
         */
        private ScopeResolver() {
        }

        /**
         * Declares, freezes and resolves one parsed module.
         *
         * @param parsed completed parse
         * @param table syntax-context derivation table
         * @param hygiene namespace-aware normalization policy
         * @return source-ordered reference-to-declaration map, retaining unresolved {@code null} values
         */
        @NotNull
        static Map<Span, Span> resolve(@NotNull final MiniCFrontEnd.Parsed parsed,
                @NotNull final HygieneTable table,
                @NotNull final Hygiene hygiene) {
            final SyntaxNode file = parsed.tree().root();
            final Scope<MiniScopeGraph.VarDecl> root = Scope.root(hygiene);
            for (final SyntaxNode item : file.children()) {
                final MiniCKind kind = kind(item);
                if (kind == MiniCKind.VARIABLE || kind == MiniCKind.FUNCTION) {
                    declare(item, MiniScopeGraph.Ns.ITEM, root, table);
                }
            }
            root.freeze();

            final LinkedHashMap<Span, Span> bindings = new LinkedHashMap<>();
            for (final SyntaxNode item : file.children()) {
                final MiniCKind kind = kind(item);
                if (kind == MiniCKind.VARIABLE) {
                    resolveReferences(item, root, table, bindings);
                } else if (kind == MiniCKind.FUNCTION) {
                    resolveFunction(item, root, table, bindings);
                }
            }
            return Collections.unmodifiableMap(bindings);
        }

        /**
         * Builds and freezes a function scope, then walks its body blocks.
         *
         * @param function function node
         * @param root frozen item scope
         * @param table syntax-context derivation table
         * @param bindings binding destination
         */
        private static void resolveFunction(@NotNull final SyntaxNode function,
                @NotNull final Scope<MiniScopeGraph.VarDecl> root,
                @NotNull final HygieneTable table,
                @NotNull final LinkedHashMap<Span, Span> bindings) {
            final Scope<MiniScopeGraph.VarDecl> parameters = root.child();
            for (final SyntaxNode child : function.children()) {
                if (kind(child) == MiniCKind.PARAM) {
                    declare(child, MiniScopeGraph.Ns.LOCAL, parameters, table);
                }
            }
            parameters.freeze();
            for (final SyntaxNode child : function.children()) {
                if (kind(child) == MiniCKind.BLOCK) {
                    resolveBlocks(child, parameters, table, bindings);
                }
            }
        }

        /**
         * Walks block scopes in document order with an explicit frame stack.
         *
         * @param first outer function-body block
         * @param parent frozen parameter scope
         * @param table syntax-context derivation table
         * @param bindings binding destination
         */
        private static void resolveBlocks(@NotNull final SyntaxNode first,
                @NotNull final Scope<MiniScopeGraph.VarDecl> parent,
                @NotNull final HygieneTable table,
                @NotNull final LinkedHashMap<Span, Span> bindings) {
            final ArrayDeque<BlockFrame> pending = new ArrayDeque<>();
            pending.push(frame(first, parent, table));
            while (!pending.isEmpty()) {
                final BlockFrame current = pending.peek();
                if (current.index == current.children.size()) {
                    pending.pop();
                    continue;
                }
                final SyntaxNode child = current.children.get(current.index++);
                if (kind(child) == MiniCKind.BLOCK) {
                    pending.push(frame(child, current.scope, table));
                } else {
                    resolveReferences(child, current.scope, table, bindings);
                }
            }
        }

        /**
         * Creates one block frame after declaring and freezing all direct locals.
         *
         * @param block block node
         * @param parent frozen lexical parent
         * @param table syntax-context derivation table
         * @return initialized frame
         */
        @NotNull
        private static BlockFrame frame(@NotNull final SyntaxNode block,
                @NotNull final Scope<MiniScopeGraph.VarDecl> parent,
                @NotNull final HygieneTable table) {
            final Scope<MiniScopeGraph.VarDecl> scope = parent.child();
            final List<SyntaxNode> children = block.children();
            for (final SyntaxNode child : children) {
                if (kind(child) == MiniCKind.LOCAL) {
                    declare(child, MiniScopeGraph.Ns.LOCAL, scope, table);
                }
            }
            scope.freeze();
            return new BlockFrame(children, scope);
        }

        /**
         * Resolves all name-reference descendants without entering nested blocks.
         *
         * @param start subtree root
         * @param scope frozen lexical scope
         * @param table syntax-context derivation table
         * @param bindings binding destination
         */
        private static void resolveReferences(@NotNull final SyntaxNode start,
                @NotNull final Scope<MiniScopeGraph.VarDecl> scope,
                @NotNull final HygieneTable table,
                @NotNull final LinkedHashMap<Span, Span> bindings) {
            final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
            pending.push(start);
            while (!pending.isEmpty()) {
                final SyntaxNode node = pending.pop();
                final MiniCKind nodeKind = kind(node);
                if (nodeKind == MiniCKind.NAME_REF) {
                    final SyntaxToken identifier = node.token(MiniCKind.KINDS.kind(MiniCKind.IDENT));
                    if (identifier != null) {
                        final Span reference = identifier.span();
                        final Name name = Name.of(identifier.text());
                        final int context = table.contextOf(reference);
                        Resolution<MiniScopeGraph.VarDecl> result =
                                scope.resolve(name, MiniScopeGraph.Ns.LOCAL, context);
                        if (result instanceof Resolution.NotFound<MiniScopeGraph.VarDecl>) {
                            result = scope.resolve(name, MiniScopeGraph.Ns.ITEM, context);
                        }
                        final Span target = result instanceof final Resolution.Found<MiniScopeGraph.VarDecl> found
                                ? found.symbol().span() : null;
                        bindings.put(reference, target);
                    }
                    continue;
                }
                if (node != start && nodeKind == MiniCKind.BLOCK) {
                    continue;
                }
                final List<SyntaxNode> children = node.children();
                for (int index = children.size() - 1; index >= 0; index--) {
                    pending.push(children.get(index));
                }
            }
        }

        /**
         * Declares the direct identifier of one declaration node when present.
         *
         * @param node declaration node
         * @param namespace local or item namespace
         * @param scope open destination scope
         * @param table syntax-context derivation table
         */
        private static void declare(@NotNull final SyntaxNode node,
                @NotNull final MiniScopeGraph.Ns namespace,
                @NotNull final Scope<MiniScopeGraph.VarDecl> scope,
                @NotNull final HygieneTable table) {
            final SyntaxToken identifier = node.token(MiniCKind.KINDS.kind(MiniCKind.IDENT));
            if (identifier != null) {
                final Span span = identifier.span();
                scope.declare(new MiniScopeGraph.VarDecl(
                        Name.of(identifier.text()), namespace, table.contextOf(span), span));
            }
        }

        /**
         * Converts a registry-owned syntax kind to its MiniC declaration.
         *
         * @param node syntax node
         * @return non-null MiniC kind
         */
        @NotNull
        private static MiniCKind kind(@NotNull final SyntaxNode node) {
            return Objects.requireNonNull(MiniCKind.KINDS.constant(node.kind()), "kind");
        }
    }

    /**
     * Retains one frozen block scope and the next direct child to visit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockFrame {

        /**
         * Direct block children in source order.
         */
        @NotNull
        private final List<SyntaxNode> children;

        /**
         * Frozen scope containing direct local declarations.
         */
        @NotNull
        private final Scope<MiniScopeGraph.VarDecl> scope;

        /**
         * Index of the next child to visit.
         */
        private int index;

        /**
         * Creates a frame at its first child.
         *
         * @param children direct block children
         * @param scope frozen block scope
         */
        BlockFrame(@NotNull final List<SyntaxNode> children,
                @NotNull final Scope<MiniScopeGraph.VarDecl> scope) {
            this.children = List.copyOf(children);
            this.scope = scope;
        }
    }
}
