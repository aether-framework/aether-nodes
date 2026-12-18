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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the reusable text directive handlers through complete preprocessing runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextDirectivesTest {

    @Test
    @DisplayName("define supports object function and empty parameter-list forms")
    void definesTemplateForms() {
        final TextFixtures.Run run = TextFixtures.run(
                "@define X value\n"
                        + "@define f(a,b) [${a}|${b}]\n"
                        + "@define z() Z\n"
                        + "@define object (a)\n"
                        + "${X} ${f(1,2)} ${z()} ${object}\n");

        assertAll(
                () -> assertThat(run.result().text().asString())
                        .isEqualTo("\n\n\n\nvalue [1|2] Z (a)\n"),
                () -> assertThat(((TemplateTextMacro) run.result().macros().find("f")).parameters())
                        .containsExactly("a", "b"),
                () -> assertThat(((TemplateTextMacro) run.result().macros().find("object")).parameters())
                        .isEmpty());
    }

    @Test
    @DisplayName("define diagnoses missing malformed and duplicate parameter names")
    void rejectsMalformedDefinitions() {
        final TextFixtures.Run run = TextFixtures.run(
                "@define\n@define 9\n@define f(a\n@define f(a,a) x\n@define f(a b)\n");

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .containsExactly("AN0430", "AN0430", "AN0430", "AN0430", "AN0430"),
                () -> assertThat(messages(run.diagnostics())).containsExactly(
                        "`define` expects a macro name",
                        "`define` expects a macro name",
                        "`define` expects a parameter list of distinct macro names",
                        "`define` expects a parameter list of distinct macro names",
                        "`define` expects a parameter list of distinct macro names"));
    }

    @Test
    @DisplayName("undefine removes a macro and reports only trailing text")
    void undefinesAndReportsExtraText() {
        final TextFixtures.Run run = TextFixtures.run(
                "@define X value\n@undef X extra\n${X}\n@undef\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n\n${X}\n\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .containsExactly("AN0431", "AN0448", "AN0430"),
                () -> assertThat(messages(run.diagnostics())).containsExactly(
                        "extra tokens after `undef`",
                        "unknown macro `X`",
                        "`undef` expects a macro name"));
    }

    @Test
    @DisplayName("include accepts raw and quoted requests and rejects empty or unmatched quotes")
    void parsesIncludeRequests() {
        final TextFixtures.Run run = TextFixtures.run(
                TextFixtures.cfgBuilder().build(),
                "@include \"a.cfg\"\n@include a.cfg\n@include \"a.cfg\n@include\n",
                java.util.Map.of("/a.cfg", "A\n"));

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("A\n\nA\n\n\n\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0430", "AN0430"));
    }

    @Test
    @DisplayName("once reports extra text after marking the resource")
    void reportsOnceExtraText() {
        final TextFixtures.Run run = TextFixtures.run("@once extra\n");

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0431"),
                () -> assertThat(messages(run.diagnostics())).containsExactly("extra tokens after `once`"));
    }

    @Test
    @DisplayName("error and warning use directive names for empty messages")
    void reportsExplicitDiagnostics() {
        final TextFixtures.Run run = TextFixtures.run(
                "@error bad configuration\n@error\n@warning take care\n@warning\n");

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .containsExactly("AN0434", "AN0434", "AN0435", "AN0435"),
                () -> assertThat(messages(run.diagnostics()))
                        .containsExactly("bad configuration", "error", "take care", "warning"),
                () -> assertThat(run.result().errorProof()).isNotNull());
    }

    @Test
    @DisplayName("explicit messages are truncated at a code point boundary")
    void truncatesExplicitMessages() {
        final String message = "x".repeat(4_095) + "😀" + "tail";
        final TextFixtures.Run run = TextFixtures.run("@error " + message + "\n");
        final String reported = run.diagnostics().snapshot().all().getFirst().message().toPlainString();

        assertAll(
                () -> assertThat(reported).hasSize(4_098),
                () -> assertThat(reported).isEqualTo("x".repeat(4_095) + "..."));
    }

    @Test
    @DisplayName("promoted warning carries an error proof into the result")
    void carriesPromotedWarningProof() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().warningsAsErrors(true).build();
        final CustomRun run = runWithPolicy("@warning danger\n", policy);

        assertAll(
                () -> assertThat(run.diagnostics.snapshot().all().getFirst().severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(run.result.errorProof()).isNotNull());
    }

    @Test
    @DisplayName("line remapping records a positive line and optional presented name")
    void remapsLines() {
        final TextFixtures.Run run = TextFixtures.run("@line 100 \"v.cfg\"\nx\n");
        final PresumedPosition position = run.root().map().presumedPosition(
                run.root().id(), 18, ColumnUnit.UTF16);

        assertThat(position).isEqualTo(new PresumedPosition("v.cfg", 100, 1));
    }

    @Test
    @DisplayName("line rejects zero overflow non-digits missing values and unclosed names")
    void rejectsMalformedLineDirectives() {
        final TextFixtures.Run run = TextFixtures.run(
                "@line 0\n@line 2147483648\n@line 12a\n@line\n@line 5 \"x\n");

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .containsExactly("AN0433", "AN0433", "AN0433", "AN0430", "AN0430"),
                () -> assertThat(messages(run.diagnostics())).containsExactly(
                        "invalid line number `0`",
                        "invalid line number `2147483648`",
                        "invalid line number `12a`",
                        "`line` expects a line number",
                        "`line` expects a line number and an optional quoted name"));
    }

    @Test
    @DisplayName("line keeps a valid remap while reporting trailing text")
    void remapsDespiteExtraText() {
        final TextFixtures.Run run = TextFixtures.run("@line 5 \"x\" y\nz\n");
        final PresumedPosition position = run.root().map().presumedPosition(
                run.root().id(), 14, ColumnUnit.UTF16);

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0431"),
                () -> assertThat(position).isEqualTo(new PresumedPosition("x", 5, 1)));
    }

    @Test
    @DisplayName("multiple remaps stay ordered and are visible to later handlers")
    void exposesPendingRemapsToHandlers() {
        final AtomicInteger observed = new AtomicInteger();
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .directive("capture", (context, line) -> {
                    observed.set(context.presumedLine(line));
                    return de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome.done();
                })
                .build();
        final TextFixtures.Run run = TextFixtures.run(
                processor,
                "@line 100 \"a\"\n@capture\n@line 200 \"b\"\nx\n",
                Map.of());

        assertAll(
                () -> assertThat(observed).hasValue(100),
                () -> assertThat(run.root().map().lineRemaps(run.root().id())).hasSize(2),
                () -> assertThat(run.root().map().lineRemaps(run.root().id()).get(0).offset())
                        .isLessThan(run.root().map().lineRemaps(run.root().id()).get(1).offset()));
    }

    /**
     * Extracts diagnostic messages in emission order.
     *
     * @param diagnostics the open collector
     * @return the plain messages
     */
    @NotNull
    private static List<String> messages(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::message)
                .map(message -> message.toPlainString())
                .toList();
    }

    /**
     * Runs the standard processor with one explicit diagnostic policy.
     *
     * @param text the root input
     * @param policy the diagnostic policy
     * @return the collector and result
     */
    @NotNull
    private static CustomRun runWithPolicy(@NotNull final String text,
            @NotNull final DiagnosticPolicy policy) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", text), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create(policy);
        final TextPreprocessResult result = TextFixtures.cfgBuilder().build().run(
                PreprocessRequest.of(root, diagnostics));
        return new CustomRun(diagnostics, result);
    }

    /**
     * Holds a policy-controlled run.
     *
     * @param diagnostics the open collector
     * @param result the preprocessing result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CustomRun(@NotNull Diagnostics diagnostics, @NotNull TextPreprocessResult result) {
    }
}
