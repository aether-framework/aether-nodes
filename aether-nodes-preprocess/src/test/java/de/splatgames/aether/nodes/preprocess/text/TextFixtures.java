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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Builds literal text-preprocessor fixtures shared by scenario tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextFixtures {

    /**
     * Prevents construction of the fixture namespace.
     */
    private TextFixtures() {
    }

    /**
     * Creates the complete configuration-language fixture builder.
     *
     * @return a new builder with every text kit directive
     */
    @NotNull
    static TextPreprocessor.Builder cfgBuilder() {
        return TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@").withOpaqueRegion("/*", "*/"))
                .directive("define", TextDirectives.define())
                .directive("undef", TextDirectives.undefine())
                .directive("include", TextDirectives.include())
                .directive("once", TextDirectives.once())
                .directive("error", TextDirectives.error())
                .directive("warning", TextDirectives.warning())
                .directive("line", TextDirectives.line())
                .conditionals(
                        ConditionalKeywords.of("if", "elif", "else", "endif")
                                .withDefinedForms("ifdef", "ifndef", null, null),
                        ConditionEvaluators.definedAndBooleans())
                .substitution(SubstitutionSyntax.delimited("${", "}").withEscape("$${"));
    }

    /**
     * Runs the complete fixture over one root and optional in-memory resources.
     *
     * @param processor the immutable processor
     * @param text the root text
     * @param files in-memory resource paths and contents
     * @return the root, diagnostics, and result
     */
    @NotNull
    static Run run(@NotNull final TextPreprocessor processor,
            @NotNull final String text,
            @NotNull final Map<String, String> files) {
        return run(processor, text, files, Cancellation.NONE);
    }

    /**
     * Runs the complete fixture with an observable cancellation source.
     *
     * @param processor the immutable processor
     * @param text the root text
     * @param files in-memory resource paths and contents
     * @param cancellation cancellation source used to count or stop work
     * @return the root, diagnostics, and result
     */
    @NotNull
    static Run run(@NotNull final TextPreprocessor processor,
            @NotNull final String text,
            @NotNull final Map<String, String> files,
            @NotNull final Cancellation cancellation) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", text), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(files))
                .withCancellation(cancellation);
        final TextPreprocessResult result = processor.run(request);
        return new Run(root, diagnostics, result);
    }

    /**
     * Runs the complete fixture without additional resources.
     *
     * @param text the root text
     * @return the root, diagnostics, and result
     */
    @NotNull
    static Run run(@NotNull final String text) {
        return run(cfgBuilder().build(), text, Map.of());
    }

    /**
     * Returns every emitted code id in diagnostic order.
     *
     * @param diagnostics the open collector
     * @return code ids including duplicates
     */
    @NotNull
    static List<String> codeIds(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }

    /**
     * Holds one completed fixture run.
     *
     * @param root the root source unit
     * @param diagnostics the open collector containing run diagnostics
     * @param result the preprocessing result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Run(@NotNull SourceUnit root,
            @NotNull Diagnostics diagnostics,
            @NotNull TextPreprocessResult result) {
    }
}
