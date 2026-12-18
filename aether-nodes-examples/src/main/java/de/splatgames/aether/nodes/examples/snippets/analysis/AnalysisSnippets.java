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

import de.splatgames.aether.nodes.analysis.IndexedInterner;
import de.splatgames.aether.nodes.analysis.Interner;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.NameSuggestions;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.ResolutionDiagnostics;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.Visibility;
import de.splatgames.aether.nodes.analysis.scope.LexicalEnv;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete name, symbol, scope, resolution, diagnostic, suggestion and interner examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AnalysisSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private AnalysisSnippets() {
    }

    /**
     * Declares namespaces and a structural symbol record.
     *
     * @return {@code function count}
     */
    @NotNull
    public static String analysisSymbols() {
        // @formatter:off
        // @start region="analysisSymbols"
        /**
         * Defines value and overloadable function namespaces for the example.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        enum Ns implements Namespace {
            /**
             * Value namespace without overloads.
             */
            VALUE,
            /**
             * Function namespace with overloads.
             */
            FUNCTION {
                /**
                 * Enables overload sets for functions.
                 *
                 * @return {@code true}
                 */
                @Override
                public boolean allowsOverloads() {
                    return true;
                }
            }
        }
        /**
         * Represents a declaration by name and namespace.
         *
         * @param name the declaration name
         * @param namespace the declaration namespace
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Var(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
        }
        final Symbol value = new Var(Name.of("count"), Ns.VALUE);
        final Symbol function = new Var(Name.of("count"), Ns.FUNCTION);
        return function.namespace().displayName() + " " + value.name();
        // @end
        // @formatter:on
    }

    /**
     * Handles every symbol-resolution outcome with an exhaustive switch.
     *
     * @return {@code cannot find lenght, did you mean length}
     */
    @NotNull
    public static String analysisResolution() {
        // @formatter:off
        // @start region="analysisResolution"
        final Var length = new Var(Name.of("length"), Ns.VALUE);
        final Resolution<Var> resolution = new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
        return switch (resolution) {
            case Resolution.Found<Var>(final Var symbol) -> "found " + symbol.name();
            case Resolution.Overloaded<Var>(final List<Var> candidates) -> "overloaded " + candidates.size();
            case Resolution.Ambiguous<Var>(final List<Var> candidates) -> "ambiguous " + candidates.size();
            case Resolution.NotFound<Var>(final Name name, final List<Var> suggestions) -> suggestions.isEmpty()
                    ? "cannot find " + name
                    : "cannot find " + name + ", did you mean " + suggestions.getFirst().name();
            case Resolution.Inaccessible<Var>(final Var symbol, final String reason) ->
                    "cannot access " + symbol.name() + ": " + reason;
        };
        // @end
        // @formatter:on
    }

    /**
     * Builds and resolves a frozen scope hierarchy.
     *
     * @return {@code length 2}
     */
    @NotNull
    public static String analysisScope() {
        // @formatter:off
        // @start region="analysisScope"
        final Scope<Var> root = Scope.root();
        final Var length = new Var(Name.of("length"), Ns.VALUE);
        root.declare(length);
        root.freeze();
        final Scope<Var> block = root.child();
        block.declare(new Var(Name.of("width"), Ns.VALUE));
        block.freeze();
        final Resolution<Var> resolved = block.resolve(Name.of("length"), Ns.VALUE);
        return resolved instanceof Resolution.Found<Var>(final Var symbol)
                ? symbol.name() + " " + block.visible(Ns.VALUE).size()
                : "missing";
        // @end
        // @formatter:on
    }

    /**
     * Extends a persistent declaration-before-use environment.
     *
     * @return {@code 0 1 length}
     */
    @NotNull
    public static String analysisLexicalEnv() {
        // @formatter:off
        // @start region="analysisLexicalEnv"
        final LexicalEnv<Var> before = LexicalEnv.empty();
        final LexicalEnv<Var> after = before.with(new Var(Name.of("length"), Ns.VALUE));
        final Resolution<Var> resolved = after.resolve(Name.of("length"), Ns.VALUE);
        return before.depth() + " " + after.depth() + " "
                + (resolved instanceof Resolution.Found<Var>(final Var symbol) ? symbol.name() : "missing");
        // @end
        // @formatter:on
    }

    /**
     * Converts an unresolved name into a coded diagnostic.
     *
     * @return {@code AN0521 true}
     */
    @NotNull
    public static String analysisResolutionDiagnostics() {
        // @formatter:off
        // @start region="analysisResolutionDiagnostics"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "length lenght"));
        final Var length = new Var(Name.of("length"), Ns.VALUE);
        final Resolution.NotFound<Var> missing =
                new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported proof = ResolutionDiagnostics.notFound(
                diagnostics, unit.span(7, 13), Ns.VALUE, missing, symbol -> unit.span(0, 6));
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        return diagnostic.code() + " " + diagnostics.vouchesFor(proof);
        // @end
        // @formatter:on
    }

    /**
     * Reports a declaration rejected by an explicit visibility policy.
     *
     * @return {@code AN0523}
     */
    @NotNull
    public static String inaccessibleName() {
        // @formatter:off
        // @start region="inaccessibleName"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.calc", "secret"));
        final Var secret = new Var(Name.of("secret"), Ns.VALUE);
        final Visibility<Var> visibility = symbol -> "private to its module";
        final Resolution.Inaccessible<Var> inaccessible =
                new Resolution.Inaccessible<>(secret, visibility.denial(secret));
        final Diagnostics diagnostics = Diagnostics.create();
        final ErrorReported _ = ResolutionDiagnostics.inaccessible(
                diagnostics, unit.span(), inaccessible);
        return diagnostics.finish().all().getFirst().code().id();
        // @end
        // @formatter:on
    }

    /**
     * Ranks visible symbols as typo suggestions.
     *
     * @return {@code length}
     */
    @NotNull
    public static String analysisSuggestions() {
        // @formatter:off
        // @start region="analysisSuggestions"
        final Var length = new Var(Name.of("length"), Ns.VALUE);
        final Var left = new Var(Name.of("left"), Ns.VALUE);
        final List<Var> ranked = NameSuggestions.rank(Name.of("lenght"), List.of(length, left));
        return String.join(", ", ranked.stream().map(symbol -> symbol.name().text()).toList());
        // @end
        // @formatter:on
    }

    /**
     * Canonicalises names and assigns dense identifiers.
     *
     * @return {@code true 0 1 y}
     */
    @NotNull
    public static String analysisInterner() {
        // @formatter:off
        // @start region="analysisInterner"
        final Interner<Name> names = Interner.create();
        final Name canonical = names.intern(Name.of("x"));
        final Name again = names.intern(Name.of("x"));
        final IndexedInterner<Name> indexed = IndexedInterner.create();
        final int x = indexed.idOf(Name.of("x"));
        final int y = indexed.idOf(Name.of("y"));
        return (canonical == again) + " " + x + " " + y + " " + indexed.valueOf(y);
        // @end
        // @formatter:on
    }

    /**
     * Defines the namespace used by snippets that focus on results rather than namespace declaration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Ns implements Namespace {
        /**
         * Value namespace without overloads.
         */
        VALUE
    }

    /**
     * Defines the structural symbol used by resolution and suggestion snippets.
     *
     * @param name the declaration name
     * @param namespace the declaration namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Var(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
    }
}
