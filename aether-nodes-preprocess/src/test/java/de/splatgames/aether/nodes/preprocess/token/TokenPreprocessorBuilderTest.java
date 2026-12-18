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

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.preprocess.include.IncludeOptions;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token-preprocessor builder validation, defaults, and snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorBuilderTest {

    @Test
    @DisplayName("all three structural options are required")
    void requiresStructuralOptions() {
        final TokenPreprocessor.Builder builder = TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER);

        assertThatIllegalStateException().isThrownBy(builder::build)
                .withMessageContaining("identifier");
        builder.identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)));
        assertThatIllegalStateException().isThrownBy(builder::build)
                .withMessageContaining("parentheses");
        builder.parentheses(parentheses());
        assertThatIllegalStateException().isThrownBy(builder::build)
                .withMessageContaining("operators");
    }

    @Test
    @DisplayName("stringize requires a rule and operators cannot equal parentheses")
    void validatesCrossOptionKinds() {
        final TokenPreprocessor.Builder missingRule = baseBuilder()
                .operators(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH), null,
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA));
        final TokenPreprocessor.Builder parentCollision = TokenPreprocessor
                .builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN))
                .parentheses(parentheses());

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(missingRule::build)
                        .withMessageContaining("stringize"),
                () -> assertThatIllegalStateException().isThrownBy(parentCollision::build)
                        .withMessageContaining("parentheses"));
    }

    @Test
    @DisplayName("individual options reject malformed values immediately")
    void rejectsMalformedOptions() {
        final TokenPreprocessor.Builder builder = TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER);
        final ProceduralMacro builtin = ProceduralMacro.objectLike(
                "clock", (invocation, out) -> MacroResult.expanded());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.identifiers(KindSet.empty(MiniCpp.KINDS.registry()))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.identifiers(
                                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE)))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.operators(
                                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                                MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.lexOptions(LexOptions.defaults().withRange(0, 1))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.variadicArguments("")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.variadicOptional("")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.definedOperator("")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.macro(builtin).macro(builtin))
                        .withMessageContaining("duplicate"));
    }

    @Test
    @DisplayName("configured macro names must be distinct")
    void requiresDistinctConfiguredNames() {
        final TokenPreprocessor.Builder builder = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .variadicArguments("args")
                .variadicOptional("args");

        assertThatIllegalStateException().isThrownBy(builder::build)
                .withMessageContaining("distinct");
    }

    @Test
    @DisplayName("defaults build and reused builders do not mutate prior engines")
    void snapshotsReusableBuilder() {
        final TokenPreprocessor.Builder builder = baseBuilder()
                .operators(null, MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA));
        final TokenPreprocessor first = builder.build();
        final ProceduralMacro builtin = ProceduralMacro.objectLike(
                "clock", (invocation, out) -> {
                    out.synthesized(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER), "1");
                    return MacroResult.expanded();
                });
        final TokenPreprocessor second = builder.macro(builtin).build();
        final MacroTable empty = MacroTable.empty();

        final ExpandedTokens firstOutput = run(first, "clock", empty);
        final ExpandedTokens secondOutput = run(second, "clock", empty);

        assertAll(
                () -> assertThat(first.toString())
                        .isEqualTo("TokenPreprocessor[identifiers=1, builtins=0, directives=0, "
                                + "includeMode=TEXTUAL, detail=FULL, overflow=ABORT]"),
                () -> assertThat(second.toString())
                        .isEqualTo("TokenPreprocessor[identifiers=1, builtins=1, directives=0, "
                                + "includeMode=TEXTUAL, detail=FULL, overflow=ABORT]"),
                () -> assertThat(firstOutput.macros()).isSameAs(empty),
                () -> assertThat(secondOutput.macros().names()).containsExactly("clock"),
                () -> assertThat(firstOutput.text(0)).isEqualTo("clock"),
                () -> assertThat(secondOutput.text(0)).isEqualTo("1"));
    }

    @Test
    @DisplayName("directive setters reject nulls, empty names, and duplicate names immediately")
    void validatesDirectiveSetters() {
        final TokenPreprocessor.Builder builder = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.directives(null)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        builder.directive(null, (context, line) -> DirectiveOutcome.done())),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.directive("x", null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder.directive(
                        "", (context, line) -> DirectiveOutcome.done())),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.includes(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.unknownDirectives(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.directivesInArguments(null)));

        builder.directive("x", (context, line) -> DirectiveOutcome.done());
        assertThatIllegalArgumentException().isThrownBy(() ->
                builder.directive("x", (context, line) -> DirectiveOutcome.done()));
    }

    @Test
    @DisplayName("handlers and conditionals require syntax and reserve distinct names")
    void validatesDirectiveCrossOptions() {
        final TokenPreprocessor.Builder handlersWithoutSyntax = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .directive("x", (context, line) -> DirectiveOutcome.done());
        final TokenPreprocessor.Builder conditionsWithoutSyntax = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .conditionals(ConditionalKeywords.c(), (context, line) -> Condition.of(true));
        final TokenPreprocessor.Builder introducerCollision = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .directives(TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)));
        final TokenPreprocessor.Builder handlerFirst = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .directives(TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH)))
                .directive("if", (context, line) -> DirectiveOutcome.done());
        final TokenPreprocessor.Builder conditionFirst = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .directives(TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH)))
                .conditionals(ConditionalKeywords.c(), (context, line) -> Condition.of(true));

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(handlersWithoutSyntax::build)
                        .withMessage("directive handlers require a directive syntax"),
                () -> assertThatIllegalStateException().isThrownBy(conditionsWithoutSyntax::build)
                        .withMessage("directive handlers require a directive syntax"),
                () -> assertThatIllegalStateException().isThrownBy(introducerCollision::build)
                        .withMessage("directive introducer must not be a macro-name kind"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> handlerFirst.conditionals(
                        ConditionalKeywords.c(), (context, line) -> Condition.of(true))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> conditionFirst.directive(
                        "if", (context, line) -> DirectiveOutcome.done())));
    }

    @Test
    @DisplayName("directive defaults and builder snapshots remain independent")
    void snapshotsDirectiveConfiguration() {
        final TokenPreprocessor.Builder builder = baseBuilder()
                .operators(null, null, MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .directives(TokenDirectiveSyntax.lineStart(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH)))
                .directive("a", (context, line) -> new DirectiveOutcome.EmitCopy(line.argument()));
        final TokenPreprocessor first = builder.build();
        final TokenPreprocessor second = builder
                .unknownDirectives(UnknownDirectivePolicy.PASS_THROUGH)
                .includes(IncludeOptions.structural())
                .directivesInArguments(ArgumentDirectivePolicy.REJECT)
                .directive("b", (context, line) -> new DirectiveOutcome.EmitCopy(line.argument()))
                .build();
        final ExpandedTokens firstOutput = run(first, "#a one\n#b two", MacroTable.empty());
        final ExpandedTokens secondOutput = run(second, "#a one\n#b two", MacroTable.empty());

        assertAll(
                () -> assertThat(MiniCpp.spellings(firstOutput)).isEqualTo("one"),
                () -> assertThat(MiniCpp.spellings(secondOutput)).isEqualTo("one two"),
                () -> assertThat(first.toString()).contains("directives=1", "includeMode=TEXTUAL"),
                () -> assertThat(second.toString()).contains("directives=2", "includeMode=STRUCTURAL"));
    }

    /**
     * Creates a builder with identifiers and parentheses configured.
     *
     * @return mutable builder
     */
    @NotNull
    private static TokenPreprocessor.Builder baseBuilder() {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(parentheses());
    }

    /**
     * Returns the fixture invocation pair.
     *
     * @return parenthesis pair
     */
    @NotNull
    private static BracketPair parentheses() {
        return new BracketPair(
                MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN));
    }

    /**
     * Runs one engine over a root.
     *
     * @param processor configured processor
     * @param text root text
     * @param table predefined table
     * @return expanded output
     */
    @NotNull
    private static ExpandedTokens run(@NotNull final TokenPreprocessor processor,
            @NotNull final String text,
            @NotNull final MacroTable table) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", text));
        return processor.run(PreprocessRequest.of(root, Diagnostics.create()), table);
    }
}
