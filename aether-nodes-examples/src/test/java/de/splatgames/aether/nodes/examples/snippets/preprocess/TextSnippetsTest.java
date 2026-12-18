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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.text.ProceduralTextMacro;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectives;
import de.splatgames.aether.nodes.preprocess.text.TextMacroTable;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every result and failure branch of the compiled text-preprocessing snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextSnippetsTest {

    @Test
    @DisplayName("the complete preprocessor snippet expands an included definition")
    void textPreprocessorExpandsInclude() {
        assertEquals("\n\n\nHello, world!\n", TextSnippets.textPreprocessor());
    }

    @Test
    @DisplayName("once directives keep a repeatedly included resource to one expansion")
    void includeOnceKeepsOneExpansion() {
        assertEquals("\ncommon\n\n\n[ENTERED, SKIPPED_ONCE]", TextSnippets.textIncludeOnce());
    }

    @Test
    @DisplayName("line directives remap the following physical source line")
    void lineDirectiveChangesPresumedPosition() {
        assertEquals(new PresumedPosition("v.cfg", 100, 1), TextSnippets.textLineRemap());
    }

    @Test
    @DisplayName("directive and substitution syntax snippets retain every configured delimiter")
    void syntaxSnippetsRetainConfiguration() {
        final TextDirectiveSyntax directives = TextSnippets.textDirectiveSyntax();
        final SubstitutionSyntax substitutions = TextSnippets.substitutionSyntax();

        assertAll(
                () -> assertEquals("@", directives.prefix()),
                () -> assertFalse(directives.isColumnZero()),
                () -> assertEquals(
                        List.of(new TextDirectiveSyntax.OpaqueRegion("/*", "*/")),
                        directives.opaqueRegions()),
                () -> assertEquals("${", substitutions.open()),
                () -> assertEquals("}", substitutions.close()),
                () -> assertEquals("$${", substitutions.escape()),
                () -> assertEquals('[', substitutions.argumentOpen()),
                () -> assertEquals(';', substitutions.argumentSeparator()),
                () -> assertEquals(']', substitutions.argumentClose()),
                () -> assertEquals("\"'", substitutions.quotes()));
    }

    @Test
    @DisplayName("template macro snippet builds a sorted table and expands its parameter")
    void templateSnippetBuildsUsableTable() {
        final TextMacroTable predefined = TextSnippets.templateTextMacro();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final SnippetRun run = run("${wrap(${NAME})}\n", processor, predefined);

        assertAll(
                () -> assertEquals(List.of("NAME", "wrap"), predefined.names()),
                () -> assertEquals("<Ada>\n", run.result.text().asString()),
                () -> assertTrue(run.diagnostics.snapshot().all().isEmpty()));
    }

    @Test
    @DisplayName("procedural macro snippet expands one argument and fails without one")
    void proceduralSnippetCoversSuccessAndFailure() {
        final ProceduralTextMacro upper = TextSnippets.proceduralTextMacro();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final SnippetRun run = run(
                "${upper(hello)} ${upper}\n", processor, TextMacroTable.of(List.of(upper)));

        assertAll(
                () -> assertEquals("HELLO ${upper}\n", run.result.text().asString()),
                () -> assertSingleMessage(run.diagnostics, "upper expects one argument"));
    }

    @Test
    @DisplayName("expanding directive snippet emits expanded text and reports an empty argument")
    void directiveSnippetCoversSuccessAndFailure() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .directive("expand", TextSnippets.textDirectiveExpand())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final SnippetRun run = run(
                "@define X ok\n@expand value=${X}\n@expand\n",
                processor,
                TextMacroTable.empty());

        assertAll(
                () -> assertEquals("\nvalue=ok\n\n", run.result.text().asString()),
                () -> assertSingleMessage(run.diagnostics, "expand needs text"));
    }

    @Test
    @DisplayName("defined-and-booleans snippet selects only the active branch")
    void conditionSnippetEvaluatesConfiguredMacros() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .conditionals(
                        ConditionalKeywords.of("if", "elif", "else", "endif"),
                        TextSnippets.definedAndBooleans())
                .build();
        final SnippetRun run = run(
                "@define FLAG true\n@if FLAG\non\n@endif\n@if false\noff\n@endif\n",
                processor,
                TextMacroTable.empty());

        assertAll(
                () -> assertEquals("\n\non\n\n\n\n\n", run.result.text().asString()),
                () -> assertTrue(run.diagnostics.snapshot().all().isEmpty()));
    }

    @Test
    @DisplayName("result snippet reads text report and final macros")
    void resultSnippetReadsAllViews() {
        assertEquals(
                "\nport=8080\nsteps=2, macros=[PORT]",
                TextSnippets.textPreprocessResult());
    }

    /**
     * Asserts one diagnostic with the exact plain message.
     *
     * @param diagnostics the open collector
     * @param message the exact expected message
     */
    private static void assertSingleMessage(@NotNull final Diagnostics diagnostics,
            @NotNull final String message) {
        final DiagnosticList snapshot = diagnostics.snapshot();
        assertAll(
                () -> assertEquals(1, snapshot.size()),
                () -> assertEquals(message, snapshot.get(0).message().toPlainString()));
    }

    /**
     * Runs one standalone snippet input with an optional predefined table.
     *
     * @param text the root text
     * @param processor the immutable processor
     * @param predefined the predefined macros
     * @return the open diagnostics and immutable result
     */
    @NotNull
    private static SnippetRun run(@NotNull final String text,
            @NotNull final TextPreprocessor processor,
            @NotNull final TextMacroTable predefined) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("snippet.cfg", text));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessResult result = processor.run(
                PreprocessRequest.of(root, diagnostics), predefined);
        return new SnippetRun(diagnostics, result);
    }

    /**
     * Holds one snippet run while its diagnostic collector remains open for inspection.
     *
     * @param diagnostics the run collector
     * @param result the preprocessing result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SnippetRun(@NotNull Diagnostics diagnostics,
            @NotNull TextPreprocessResult result) {
    }
}
