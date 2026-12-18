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

package de.splatgames.aether.nodes.examples.snippets.analysis;

import de.splatgames.aether.nodes.analysis.lattice.Flat;
import de.splatgames.aether.nodes.analysis.lattice.JoinSemilattice;
import de.splatgames.aether.nodes.analysis.lattice.Lattice;
import de.splatgames.aether.nodes.analysis.lattice.Lattices;
import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.TypeStructure;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyDiagnostics;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Provides compiled inline snippets for type analysis and lattice APIs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AnalysisTypeSnippets {

    /**
     * Prevents snippet-container instantiation.
     */
    private AnalysisTypeSnippets() {
    }

    /**
     * Implements a complete type-structure SPI and resolves one inferred list element.
     *
     * @return {@code List<Int>}
     */
    @NotNull
    public static String analysisTypeStructure() {
        // @formatter:off
        // @start region="analysisTypeStructure"
        record Ty(@Nullable InferenceVar variable, @NotNull String name, @NotNull List<Ty> args) {
        }
        final TypeStructure<Ty> structure = new TypeStructure<>() {
            /**
             * Recognises a variable term.
             *
             * @param type the term to inspect
             * @return its variable, or {@code null}
             */
            @Nullable
            @Override
            public InferenceVar asVariable(@NotNull final Ty type) {
                return type.variable();
            }

            /**
             * Creates a variable term.
             *
             * @param variable the represented handle
             * @return a new variable term
             */
            @NotNull
            @Override
            public Ty fromVariable(@NotNull final InferenceVar variable) {
                return new Ty(variable, "", List.of());
            }

            /**
             * Compares structural constructors.
             *
             * @param a the first term
             * @param b the second term
             * @return whether names and arities match
             */
            @Override
            public boolean sameShape(@NotNull final Ty a, @NotNull final Ty b) {
                return a.name().equals(b.name()) && a.args().size() == b.args().size();
            }

            /**
             * Returns structural arity.
             *
             * @param type the term to inspect
             * @return its child count
             */
            @Override
            public int arity(@NotNull final Ty type) {
                return type.args().size();
            }

            /**
             * Reads one child.
             *
             * @param type the parent term
             * @param index the child index
             * @return the indexed child
             */
            @NotNull
            @Override
            public Ty child(@NotNull final Ty type, final int index) {
                return type.args().get(index);
            }

            /**
             * Rebuilds one constructor.
             *
             * @param type the original term
             * @param children the replacement children
             * @return the rebuilt term
             */
            @NotNull
            @Override
            public Ty withChildren(@NotNull final Ty type,
                                   @NotNull @Unmodifiable final List<Ty> children) {
                return new Ty(null, type.name(), children);
            }
        };
        final UnificationTable<Ty> table = UnificationTable.create();
        final InferenceVar element = table.newVar(0);
        final Ty variable = structure.fromVariable(element);
        final Ty listOfVariable = new Ty(null, "List", List.of(variable));
        final Ty listOfInt = new Ty(null, "List", List.of(new Ty(null, "Int", List.of())));
        final Unifier<Ty> unifier = Unifier.of(table, structure);
        unifier.unify(listOfVariable, listOfInt);
        final Ty resolved = unifier.resolve(listOfVariable);
        final String answer = resolved.name() + "<" + resolved.args().getFirst().name() + ">";
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Exhaustively handles every frozen unification result variant.
     *
     * @param scenario {@code unified}, {@code mismatch}, {@code infinite}, or {@code tooLarge}
     * @return a literal description of the selected result
     */
    @NotNull
    public static String analysisUnifier(@NotNull final String scenario) {
        // @formatter:off
        // @start region="analysisUnifier"
        record Ty(@Nullable InferenceVar variable, @NotNull String name, @NotNull List<Ty> args) {
        }
        final TypeStructure<Ty> structure = new TypeStructure<>() {
            /**
             * Recognises a variable term.
             *
             * @param type the term to inspect
             * @return its variable, or {@code null}
             */
            @Nullable
            @Override
            public InferenceVar asVariable(@NotNull final Ty type) {
                return type.variable();
            }

            /**
             * Creates a variable term.
             *
             * @param variable the represented handle
             * @return a new variable term
             */
            @NotNull
            @Override
            public Ty fromVariable(@NotNull final InferenceVar variable) {
                return new Ty(variable, "", List.of());
            }

            /**
             * Compares structural constructors.
             *
             * @param a the first term
             * @param b the second term
             * @return whether names and arities match
             */
            @Override
            public boolean sameShape(@NotNull final Ty a, @NotNull final Ty b) {
                return a.name().equals(b.name()) && a.args().size() == b.args().size();
            }

            /**
             * Returns structural arity.
             *
             * @param type the term to inspect
             * @return its child count
             */
            @Override
            public int arity(@NotNull final Ty type) {
                return type.args().size();
            }

            /**
             * Reads one child.
             *
             * @param type the parent term
             * @param index the child index
             * @return the indexed child
             */
            @NotNull
            @Override
            public Ty child(@NotNull final Ty type, final int index) {
                return type.args().get(index);
            }

            /**
             * Rebuilds one constructor.
             *
             * @param type the original term
             * @param children the replacement children
             * @return the rebuilt term
             */
            @NotNull
            @Override
            public Ty withChildren(@NotNull final Ty type,
                                   @NotNull @Unmodifiable final List<Ty> children) {
                return new Ty(null, type.name(), children);
            }
        };
        final UnificationTable<Ty> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final Ty intType = new Ty(null, "Int", List.of());
        final Ty boolType = new Ty(null, "Bool", List.of());
        final Ty variableType = structure.fromVariable(variable);
        final Ty expected = switch (scenario) {
            case "unified" -> intType;
            case "mismatch" -> new Ty(null, "Pair", List.of(intType, intType));
            case "infinite" -> variableType;
            default -> new Ty(null, "Pair", List.of(intType, intType));
        };
        final Ty found = switch (scenario) {
            case "unified" -> intType;
            case "mismatch" -> new Ty(null, "Pair", List.of(boolType, intType));
            case "infinite" -> new Ty(null, "List", List.of(variableType));
            default -> new Ty(null, "Pair", List.of(
                    new Ty(null, "Int", List.of()), new Ty(null, "Int", List.of())));
        };
        final int limit = scenario.equals("tooLarge") ? 1 : Unifier.DEFAULT_MAX_NODES;
        final UnifyResult<Ty> result = Unifier.of(table, structure, limit).unify(expected, found);
        final String answer = switch (result) {
            case UnifyResult.Unified<Ty> ignored -> "unified";
            case UnifyResult.Mismatch<Ty>(final Ty innerExpected, final Ty innerFound, _, _) ->
                    innerExpected.name() + " != " + innerFound.name();
            case UnifyResult.InfiniteType<Ty>(final Ty recursive, _) ->
                    "infinite ?" + recursive.variable().index();
            case UnifyResult.TooLarge<Ty>(final int maximum) -> "limit " + maximum;
        };
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Contrasts always-rollback probing with conditional commit.
     *
     * @return {@code probe/commit}
     */
    @NotNull
    public static String analysisTableSnapshots() {
        // @formatter:off
        // @start region="analysisTableSnapshots"
        final UnificationTable<String> table = UnificationTable.create();
        final InferenceVar variable = table.newVar(0);
        final String observed = table.probe(attempt -> {
            attempt.bind(variable, "probe");
            return attempt.value(variable);
        });
        final String committed = table.commitIfNonNull(attempt -> {
            attempt.bind(variable, "commit");
            return attempt.value(variable);
        });
        final String answer = observed + "/" + committed;
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Routes both bidirectional typing modes with an exhaustive switch.
     *
     * @param checking whether to create check mode
     * @return {@code infer} or {@code check Int}
     */
    @NotNull
    public static String analysisExpectation(final boolean checking) {
        // @formatter:off
        // @start region="analysisExpectation"
        final Expectation<String> expectation = checking ? Expectation.check("Int") : Expectation.infer();
        final String answer = switch (expectation) {
            case Expectation.Infer<String> ignored -> "infer";
            case Expectation.Check<String>(final String expected) -> "check " + expected;
        };
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Converts one mismatch result to its framework diagnostic code.
     *
     * @return {@code AN0540}
     */
    @NotNull
    public static String analysisUnifyDiagnostics() {
        // @formatter:off
        // @start region="analysisUnifyDiagnostics"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("example.types", "value\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final UnifyResult<String> result = new UnifyResult.Mismatch<>(
                "Int", "Bool", "Pair<Int, ?1>", "Pair<Bool, ?1>");
        UnifyDiagnostics.report(diagnostics, unit.span(0, 5), result, Function.identity());
        final Diagnostic emitted = diagnostics.finish().all().getFirst();
        final String answer = emitted.code().id();
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Uses both directions of a flat lattice.
     *
     * @return {@code top/bottom}
     */
    @NotNull
    public static String analysisFlatLattice() {
        // @formatter:off
        // @start region="analysisFlatLattice"
        final Lattice<Flat<Integer>> lattice = Flat.lattice();
        final Flat<Integer> joined = lattice.join(Flat.known(1), Flat.known(2));
        final Flat<Integer> met = lattice.meet(Flat.known(1), Flat.known(2));
        final String answer = (joined instanceof Flat.Top<Integer> ? "top" : "other")
                + "/" + (met instanceof Flat.Bottom<Integer> ? "bottom" : "other");
        // @end
        // @formatter:on
        return answer;
    }

    /**
     * Combines insertion-ordered set union with a pointwise flat semilattice.
     *
     * @return {@code bac/xy}
     */
    @NotNull
    public static String analysisLattices() {
        // @formatter:off
        // @start region="analysisLattices"
        final JoinSemilattice<Set<String>> union = Lattices.union();
        final Set<String> left = new LinkedHashSet<>(List.of("b", "a"));
        final Set<String> right = new LinkedHashSet<>(List.of("a", "c"));
        final Set<String> combined = union.join(left, right);
        final JoinSemilattice<Map<String, Flat<Integer>>> pointwise = Lattices.pointwise(Flat.lattice());
        final Map<String, Flat<Integer>> first = new LinkedHashMap<>();
        first.put("x", Flat.known(1));
        final Map<String, Flat<Integer>> second = new LinkedHashMap<>();
        second.put("x", Flat.known(2));
        second.put("y", Flat.known(3));
        final Map<String, Flat<Integer>> merged = pointwise.join(first, second);
        final String answer = String.join("", combined) + "/" + String.join("", merged.keySet());
        // @end
        // @formatter:on
        return answer;
    }
}
