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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Performs the two source checks introduced before Mote evaluation.
 *
 * <p>Duplicate functions are reported first in source order, followed by invalid assignment targets in source order.
 * Lookups use a hash map, but map iteration never reaches output. The syntax-tree walk is iterative and bounded by the
 * already materialized tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MoteChecks {

    /**
     * Prevents construction of the check container.
     */
    private MoteChecks() {
    }

    /**
     * Reports duplicate top-level functions and invalid assignment targets without finishing the collector.
     *
     * @param tree the complete recovered syntax tree
     * @param diagnostics the open collector receiving check diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    static void check(@NotNull final SyntaxTree tree, @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final MoteSyntax.File file = MoteSyntax.File.TYPE.require(tree.root());
        checkFunctions(file, diagnostics);
        checkAssignments(tree, diagnostics);
    }

    // @formatter:off
    // @start region="moteCheckFunctions"
    /**
     * Reports every repeated function name against its first declaration.
     *
     * @param file the typed complete-file view
     * @param diagnostics the open collector receiving duplicate diagnostics
     */
    private static void checkFunctions(@NotNull final MoteSyntax.File file,
                                       @NotNull final Diagnostics diagnostics) {
        final Map<String, SyntaxToken> firstByName = new HashMap<>();
        for (final MoteSyntax.Function function : file.functions()) {
            final SyntaxToken nameToken = function.name();
            if (nameToken == null) {
                continue;
            }
            final String name = nameToken.text();
            final SyntaxToken first = firstByName.putIfAbsent(name, nameToken);
            if (first != null) {
                diagnostics.emit(Diagnostic.builder(
                                MoteCodes.DUPLICATE_FUNCTION,
                                MoteCodes.DUPLICATE_FUNCTION.message(Arg.symbol("name", name)))
                        .label(Label.primary(nameToken.span()))
                        .label(Label.secondary(first.span(), "first declared here"))
                        .build());
            }
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="moteCheckAssignments"
    /**
     * Reports assignments whose left operand is not a name expression.
     *
     * @param tree the complete recovered syntax tree
     * @param diagnostics the open collector receiving assignment diagnostics
     */
    private static void checkAssignments(@NotNull final SyntaxTree tree,
                                         @NotNull final Diagnostics diagnostics) {
        for (final SyntaxNode node : tree.root().descendants()) {
            final MoteSyntax.Assign assignment = MoteSyntax.Assign.TYPE.cast(node);
            if (assignment == null) {
                continue;
            }
            final MoteSyntax.Expr target = assignment.target();
            if (target != null && !(target instanceof MoteSyntax.Name)) {
                diagnostics.error(MoteCodes.INVALID_ASSIGNMENT_TARGET, target.syntax().span());
            }
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="moteParseAndCheck"
    /**
     * Parses and checks one caller-owned source unit while leaving its collector open.
     *
     * @param unit the complete Mote source unit
     * @param diagnostics the open collector receiving all diagnostics
     * @return the recovered lossless syntax tree
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    @NotNull
    static SyntaxTree parseAndCheck(@NotNull final SourceUnit unit,
                                    @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final SyntaxTree tree = Mote.LANGUAGE.parse(unit, diagnostics, Cancellation.NONE);
        check(tree, diagnostics);
        return tree;
    }

    /**
     * Parses and checks one named string and renders all diagnostics.
     *
     * @param name the source name shown in diagnostics
     * @param text the complete Mote text
     * @return rendered diagnostics, or the empty string when the source is clean
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String report(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        final SourceMap sources = SourceMap.create(Mote.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(SourceText.of(name, text));
        final Diagnostics diagnostics = Mote.LANGUAGE.newDiagnostics();
        parseAndCheck(unit, diagnostics);
        final DiagnosticList result = diagnostics.finish();
        return Mote.LANGUAGE.render(result, sources);
    }
    // @end
    // @formatter:on

    /**
     * Checks a built-in duplicate-function and invalid-assignment sample.
     *
     * @param args unused command-line arguments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        final String text = """
                fn area(w: Int, h: Int): Int { w * h }
                fn area(side: Int): Int { side * side }
                area(2, 3) = 6;
                """;
        System.out.print(report("checks.mote", text));
    }
}
