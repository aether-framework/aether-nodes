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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.directive.TextualInclude;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies callback-scoped services exposed to token handlers and evaluators.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenDirectiveContextTest {

    @Test
    @DisplayName("handler contexts expose exact arguments and configured token syntax")
    void exposesHandlerArgumentsAndSyntax() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("inspect", (context, line) -> {
                    final TokenSlice arguments = context.argumentTokens(line);
                    final DirectiveLine equalLooking = DirectiveLine.of(
                            line.unit(), line.line(), line.nameSpan(), line.argument());
                    assertAll(
                            () -> assertThat(arguments.text()).isEqualTo("a /* c */ b"),
                            () -> assertThat(arguments.significant()).hasSize(2),
                            () -> assertThat(context.identifiers().contains(
                                    MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT))).isTrue(),
                            () -> assertThat(context.parentheses().open())
                                    .isSameAs(MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN)),
                            () -> assertThat(context.comma())
                                    .isSameAs(MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA)),
                            () -> assertThat(context.definedOperator()).isEqualTo("defined"),
                            () -> assertThat(context.currentUnit()).isSameAs(line.unit()),
                            () -> assertThatIllegalArgumentException().isThrownBy(
                                    () -> context.argumentTokens(equalLooking)));
                    return DirectiveOutcome.done();
                });
        final MiniCpp.Run run = MiniCpp.run(builder, "#inspect a /* c */ b", Map.of());

        assertThat(MiniCpp.codes(run.diagnostics())).isEmpty();
    }

    @Test
    @DisplayName("an empty directive argument returns a stable zero-length token slice")
    void exposesEmptyArgumentSlice() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("empty", (context, line) -> {
                    final TokenSlice arguments = context.argumentTokens(line);
                    assertAll(
                            () -> assertThat(arguments.size()).isZero(),
                            () -> assertThat(arguments.from()).isEqualTo(arguments.to()),
                            () -> assertThat(arguments.text()).isEmpty());
                    return DirectiveOutcome.done();
                });
        final MiniCpp.Run run = MiniCpp.run(builder, "#empty", Map.of());

        assertThat(MiniCpp.codes(run.diagnostics())).isEmpty();
    }

    @Test
    @DisplayName("evaluator contexts expose options but reject include and line-remap mutation")
    void restrictsEvaluatorMutation() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .includes(IncludeOptions.structural())
                .conditionals(ConditionalKeywords.c(), (context, line) -> {
                    assertAll(
                            () -> assertThat(context.includes().options())
                                    .isEqualTo(IncludeOptions.structural()),
                            () -> assertThatIllegalStateException().isThrownBy(
                                    () -> context.includes().include(line, "x", null)),
                            () -> assertThatIllegalStateException().isThrownBy(
                                    () -> context.includes().includeWithoutBase(line, "x")),
                            () -> assertThatIllegalStateException().isThrownBy(
                                    context.includes()::markOnce),
                            () -> assertThatIllegalStateException().isThrownBy(
                                    () -> context.remapLines(line, 1, null))
                                    .withMessage("line remapping is available only from directive handlers"));
                    return Condition.of(true);
                });
        final MiniCpp.Run run = MiniCpp.run(builder, "#if anything\nok\n#endif", Map.of());

        assertThat(MiniCpp.spellings(run.output())).isEqualTo("ok");
    }

    @Test
    @DisplayName("handler contexts become unusable immediately after callback return")
    void invalidatesHandlerContext() {
        final AtomicReference<TokenDirectiveContext> retained = new AtomicReference<>();
        final AtomicReference<DirectiveLine> retainedLine = new AtomicReference<>();
        final AtomicReference<TokenSlice> retainedArguments = new AtomicReference<>();
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("retain", (context, line) -> {
                    retained.set(context);
                    retainedLine.set(line);
                    retainedArguments.set(context.argumentTokens(line));
                    return DirectiveOutcome.done();
                });
        MiniCpp.run(builder, "#retain value", Map.of());
        final TokenDirectiveContext context = retained.get();
        final DirectiveLine line = retainedLine.get();
        final TokenSlice arguments = retainedArguments.get();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(context::sources),
                () -> assertThatIllegalStateException().isThrownBy(context::diagnostics),
                () -> assertThatIllegalStateException().isThrownBy(context::limits),
                () -> assertThatIllegalStateException().isThrownBy(context::cancellation),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.isDefined("X")),
                () -> assertThatIllegalStateException().isThrownBy(context::vocabulary),
                () -> assertThatIllegalStateException().isThrownBy(context::identifiers),
                () -> assertThatIllegalStateException().isThrownBy(context::parentheses),
                () -> assertThatIllegalStateException().isThrownBy(context::comma),
                () -> assertThatIllegalStateException().isThrownBy(context::definedOperator),
                () -> assertThatIllegalStateException().isThrownBy(context::currentUnit),
                () -> assertThatIllegalStateException().isThrownBy(context::macros),
                () -> assertThatIllegalStateException().isThrownBy(context::conditionals),
                () -> assertThatIllegalStateException().isThrownBy(context::includes),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> context.argumentTokens(line)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> context.expand(arguments, false)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> context.remapLines(line, 1, null)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> context.presumedLine(line)));
    }

    @Test
    @DisplayName("handlers observe live nested conditional depth and innermost opener")
    void exposesConditionalState() {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("state", (context, line) -> {
                    assertAll(
                            () -> assertThat(context.conditionals().depth()).isEqualTo(2),
                            () -> assertThat(context.conditionals().isActive()).isTrue(),
                            () -> assertThat(context.conditionals().innermostOpener()).isNotNull());
                    return DirectiveOutcome.done();
                });
        final MiniCpp.Run run = MiniCpp.run(
                builder, "#if 1\n#if 1\n#state\n#endif\n#endif", Map.of());

        assertThat(MiniCpp.codes(run.diagnostics())).isEmpty();
    }

    @Test
    @DisplayName("token engines validate every directive outcome contract")
    void validatesOutcomeContracts() {
        final SourceUnit foreign = SourceMap.create().addRoot(SourceText.of("foreign.c", "x"));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> MiniCpp.run(
                        MiniCpp.directiveBuilder().directive("null", (context, line) -> null),
                        "#null", Map.of())),
                () -> assertThatIllegalStateException().isThrownBy(() -> MiniCpp.run(
                        MiniCpp.directiveBuilder().directive("copy", (context, line) ->
                                new DirectiveOutcome.EmitCopy(line.unit().span(
                                        line.line().end(), line.line().end() + 1))),
                        "#copy x\nz", Map.of())),
                () -> assertThatIllegalStateException().isThrownBy(() -> MiniCpp.run(
                        MiniCpp.directiveBuilder().directive("split", (context, line) ->
                                new DirectiveOutcome.EmitCopy(line.unit().span(
                                        line.nameSpan().start(), line.nameSpan().start() + 1))),
                        "#split", Map.of())),
                () -> assertThatIllegalStateException().isThrownBy(() -> MiniCpp.run(
                        MiniCpp.directiveBuilder().directive("text", (context, line) ->
                                new DirectiveOutcome.EmitText("\"unterminated", line.line())),
                        "#text", Map.of())),
                () -> assertThatIllegalStateException().isThrownBy(() -> MiniCpp.run(
                        MiniCpp.directiveBuilder().directive("enter", (context, line) ->
                                new DirectiveOutcome.Enter(foreign)),
                        "#enter", Map.of())));
    }

    @Test
    @DisplayName("an entered unit is authorized only for the handler call that resolved it")
    void scopesEnterAuthorizationToOneCall() {
        final AtomicReference<SourceUnit> retained = new AtomicReference<>();
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .directive("resolve", (context, line) -> {
                    final TextualInclude include = context.includes().include(line, "a.h", null);
                    retained.set(((TextualInclude.Enter) include).unit());
                    return DirectiveOutcome.done();
                })
                .directive("enter", (context, line) -> new DirectiveOutcome.Enter(retained.get()));

        assertThatIllegalStateException().isThrownBy(() -> MiniCpp.run(
                builder, "#resolve\n#enter", Map.of("/a.h", "A")));
    }
}
