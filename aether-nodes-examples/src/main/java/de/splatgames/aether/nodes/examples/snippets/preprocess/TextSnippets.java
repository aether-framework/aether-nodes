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
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.text.ConditionEvaluators;
import de.splatgames.aether.nodes.preprocess.text.ExpandedText;
import de.splatgames.aether.nodes.preprocess.text.ProceduralTextMacro;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveContext;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectives;
import de.splatgames.aether.nodes.preprocess.text.TextMacroTable;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Supplies complete examples for textual preprocessing, syntaxes, macros, directives, conditions, and results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private TextSnippets() {
    }

    /**
     * Builds and runs a text preprocessor with one textual include.
     *
     * @return the fully preprocessed configuration text
     */
    @NotNull
    public static String textPreprocessor() {
        // @formatter:off
        // @start region="textPreprocessor"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", "@define NAME world\n@include \"greeting.cfg\"\n${GREETING}, ${NAME}!\n"),
                ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of(
                        "/greeting.cfg", "@define GREETING Hello\n")));
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .directive("include", TextDirectives.include())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextPreprocessResult result = processor.run(request);
        return result.text().asString();
        // @end
        // @formatter:on
    }

    /**
     * Includes one resource twice while its {@code once} directive keeps only the first expansion.
     *
     * @return the preprocessed text followed by the include-edge kinds
     */
    @NotNull
    public static String textIncludeOnce() {
        // @formatter:off
        // @start region="textIncludeOnce"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", "@include \"common.cfg\"\n@include \"common.cfg\"\n"),
                ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("include", TextDirectives.include())
                .directive("once", TextDirectives.once())
                .build();
        final TextPreprocessResult result = processor.run(PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of("/common.cfg", "@once\ncommon\n"))));
        return result.text().asString() + result.report().includes().stream()
                .map(edge -> edge.kind().toString()).toList();
        // @end
        // @formatter:on
    }

    /**
     * Applies a line directive and queries the presumed position of the following source text.
     *
     * @return the remapped name, line, and UTF-16 column
     */
    @NotNull
    public static PresumedPosition textLineRemap() {
        // @formatter:off
        // @start region="textLineRemap"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", "@line 100 \"v.cfg\"\nx\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("line", TextDirectives.line())
                .build();
        final TextPreprocessResult _ = processor.run(PreprocessRequest.of(root, diagnostics));
        return sources.presumedPosition(root.id(), 18, ColumnUnit.UTF16);
        // @end
        // @formatter:on
    }

    /**
     * Configures indented directives and a comment-shaped opaque region.
     *
     * @return the configured directive syntax
     */
    @NotNull
    public static TextDirectiveSyntax textDirectiveSyntax() {
        // @formatter:off
        // @start region="textDirectiveSyntax"
        final TextDirectiveSyntax syntax = TextDirectiveSyntax.lineStart("@")
                .withOpaqueRegion("/" + "*", "*" + "/");
        return syntax;
        // @end
        // @formatter:on
    }

    /**
     * Configures delimiters, escaping, custom argument punctuation, and two quote characters.
     *
     * @return the configured substitution syntax
     */
    @NotNull
    public static SubstitutionSyntax substitutionSyntax() {
        // @formatter:off
        // @start region="substitutionSyntax"
        final String open = "$" + Character.toString(123);
        final String close = Character.toString(125);
        final SubstitutionSyntax syntax = SubstitutionSyntax.delimited(open, close)
                .withEscape("$" + open)
                .withArguments('[', ';', ']')
                .withQuotes("\"'");
        return syntax;
        // @end
        // @formatter:on
    }

    /**
     * Builds predefined object-like and parameterized template macros in one bulk operation.
     *
     * @return the sorted immutable macro table
     */
    @NotNull
    public static TextMacroTable templateTextMacro() {
        // @formatter:off
        // @start region="templateTextMacro"
        final TemplateTextMacro name = TemplateTextMacro.of("NAME", "Ada");
        final TemplateTextMacro wrap = TemplateTextMacro.of(
                "wrap", List.of("value"), "<${value}>");
        final TextMacroTable predefined = TextMacroTable.of(List.of(name, wrap));
        return predefined;
        // @end
        // @formatter:on
    }

    /**
     * Builds a procedural upper-case macro with an explicit failure result for missing arguments.
     *
     * @return the procedural macro
     */
    @NotNull
    public static ProceduralTextMacro proceduralTextMacro() {
        // @formatter:off
        // @start region="proceduralTextMacro"
        final ProceduralTextMacro upper = ProceduralTextMacro.of("upper", (invocation, out) -> {
            if (invocation.arguments().size() != 1) {
                final ErrorReported proof = invocation.context().diagnostics().error(
                        invocation.callSite(), "upper expects one argument");
                return new MacroResult.Failed(proof);
            }
            out.checkpoint();
            out.text(invocation.argumentText(0).toUpperCase(Locale.ROOT));
            return MacroResult.expanded();
        });
        return upper;
        // @end
        // @formatter:on
    }

    /**
     * Builds a directive that expands substitutions in its argument before emitting text.
     *
     * @return the expanding directive handler
     */
    @NotNull
    public static Directive<TextDirectiveContext> textDirectiveExpand() {
        // @formatter:off
        // @start region="textDirectiveExpand"
        final Directive<TextDirectiveContext> expand = (context, line) -> {
            final ExpandedText text = context.expand(line.argument(), Set.of());
            if (text.text().isEmpty()) {
                final ErrorReported proof = context.diagnostics().error(
                        line.nameSpan(), "expand needs text");
                return new DirectiveOutcome.Failed(proof);
            }
            return new DirectiveOutcome.EmitText(text.text(), text.span());
        };
        return expand;
        // @end
        // @formatter:on
    }

    /**
     * Selects the built-in defined-name and boolean-expression evaluator.
     *
     * @return the shared evaluator
     */
    @NotNull
    public static ConditionEvaluator<TextDirectiveContext> definedAndBooleans() {
        // @formatter:off
        // @start region="definedAndBooleans"
        final ConditionEvaluator<TextDirectiveContext> evaluator =
                ConditionEvaluators.definedAndBooleans();
        return evaluator;
        // @end
        // @formatter:on
    }

    /**
     * Runs one definition and reads the result text, report, and final macro environment.
     *
     * @return a compact summary of the three result views
     */
    @NotNull
    public static String textPreprocessResult() {
        // @formatter:off
        // @start region="textPreprocessResult"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of(
                "ports.cfg", "@define PORT 8080\nport=${PORT}\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.columnZero("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextPreprocessResult result = processor.run(
                PreprocessRequest.of(root, diagnostics));
        return result.text().asString()
                + "steps=" + result.report().steps()
                + ", macros=" + result.macros().names();
        // @end
        // @formatter:on
    }
}
