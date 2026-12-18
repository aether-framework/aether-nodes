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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator;
import de.splatgames.aether.nodes.preprocess.ide.RenameFeasibility;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectives;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete examples for navigation and rename decisions over text-preprocessing provenance.
 *
 * <h2>Thread safety</h2>
 * The container has no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExpansionNavigator
 * @see RenameFeasibility
 */
public final class IdeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private IdeSnippets() {
    }

    /**
     * Maps one argument and one definition-body occurrence through text substitution provenance.
     *
     * @return the editable argument, navigation target, and sorted rename edits
     */
    @NotNull
    public static String expansionNavigator() {
        // @formatter:off
        // @start region="expansionNavigator"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("app.cfg", "@define f(p) <${p}>\nv ${f(v)}\n"));
        final TextPreprocessResult result = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build()
                .run(PreprocessRequest.of(root, Diagnostics.create()));
        final SourceUnit output = result.output();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final Span argument = output.span(4, 5);
        final Span bracket = output.span(3, 4);
        return navigator.editableOrigin(argument) + " " + navigator.navigationTarget(bracket) + " "
                + navigator.renameFeasibility(List.of(output.span(1, 2), argument));
        // @end
        // @formatter:on
    }

    /**
     * Maps one argument and one definition-body occurrence through text substitution provenance.
     *
     * <p>Shows the same navigation as {@link #expansionNavigator()} with root creation wrapped.
     *
     * @return the editable argument, navigation target, and sorted rename edits
     */
    @NotNull
    public static String navigateExpansion() {
        // @formatter:off
        // @start region="navigateExpansion"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.cfg", "@define f(p) <${p}>\nv ${f(v)}\n"));
        final TextPreprocessResult result = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build()
                .run(PreprocessRequest.of(root, Diagnostics.create()));
        final SourceUnit output = result.output();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final Span argument = output.span(4, 5);
        final Span bracket = output.span(3, 4);
        return navigator.editableOrigin(argument) + " " + navigator.navigationTarget(bracket) + " "
                + navigator.renameFeasibility(List.of(output.span(1, 2), argument));
        // @end
        // @formatter:on
    }

    /**
     * Switches exhaustively over a rejected definition-body rename.
     *
     * @return the rejection reason and responsible macro name
     */
    @NotNull
    public static String renameFeasibilitySwitch() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("app.cfg", "@define f(p) <${p}>\nv ${f(v)}\n"));
        final TextPreprocessResult result = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build()
                .run(PreprocessRequest.of(root, Diagnostics.create()));
        final SourceUnit output = result.output();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        // @formatter:off
        // @start region="renameFeasibilitySwitch"
        final RenameFeasibility feasibility = navigator.renameFeasibility(List.of(output.span(3, 4)));
        return switch (feasibility) {
            case RenameFeasibility.Allowed allowed -> allowed.edits().size() + " edits";
            case RenameFeasibility.Rejected rejected ->
                    "cannot rename: " + rejected.reason() + " of " + rejected.macroName();
        };
        // @end
        // @formatter:on
    }
}
