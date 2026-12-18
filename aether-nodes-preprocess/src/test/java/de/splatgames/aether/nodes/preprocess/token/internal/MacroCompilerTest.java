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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.PasteRule;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declarative replacement-list compilation, validation, expansion metadata, and foreign-body materialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroCompilerTest {

    /**
     * Fully configured C-like token-engine snapshot.
     */
    private static final TokenEngineConfig CONFIG = config();

    @Test
    @DisplayName("object-like hashes remain ordinary tokens")
    void objectLikeHashIsOrdinary() {
        final SourceUnit root = root("# value");
        final TokenBuffer tokens = MiniCpp.tokens(root);
        final ObjectMacro definition = ObjectMacro.of("M", slice(tokens));
        final Outcome outcome = compile(definition, root);
        final CompiledMacro compiled = required(outcome);

        assertAll(
                () -> assertThat(outcome.diagnostics()).isEmpty(),
                () -> assertThat(compiled.kind()).isEqualTo(CompiledMacro.Kind.OBJECT_MACRO),
                () -> assertThat(compiled.items()).extracting(CompiledMacro.Item::kind)
                        .containsExactly(CompiledMacro.ItemKind.TOKEN, CompiledMacro.ItemKind.TOKEN),
                () -> assertThat(compiled.body()).extracting(CompiledMacro.BodyToken::text)
                        .containsExactly("#", "value"));
    }

    @Test
    @DisplayName("parameters, paste adjacency, and variadic expansion are classified")
    void classifiesParametersAndPasteAdjacency() {
        final SourceUnit root = root("x ## y + __VA_ARGS__");
        final FunctionMacro definition = FunctionMacro.of(
                "M", List.of("x", "y"), true, slice(MiniCpp.tokens(root)));
        final CompiledMacro compiled = required(compile(definition, root));

        assertAll(
                () -> assertThat(compiled.items()).extracting(CompiledMacro.Item::kind).containsExactly(
                        CompiledMacro.ItemKind.PARAMETER,
                        CompiledMacro.ItemKind.PASTE,
                        CompiledMacro.ItemKind.PARAMETER,
                        CompiledMacro.ItemKind.TOKEN,
                        CompiledMacro.ItemKind.PARAMETER),
                () -> assertThat(compiled.items()).extracting(CompiledMacro.Item::parameterIndex)
                        .containsExactly(0, -1, 1, -1, 2),
                () -> assertThat(compiled.needsExpanded(0)).isFalse(),
                () -> assertThat(compiled.needsExpanded(1)).isFalse(),
                () -> assertThat(compiled.needsExpanded(2)).isTrue(),
                () -> assertThat(compiled.expandOrder()).containsExactly(2));
    }

    @Test
    @DisplayName("pre-expansion order follows first plain parameter use")
    void expansionOrderFollowsFirstUse() {
        final SourceUnit root = root("b + a + b + c ## suffix");
        final FunctionMacro definition = FunctionMacro.of(
                "M", List.of("a", "b", "c"), false, slice(MiniCpp.tokens(root)));
        final CompiledMacro compiled = required(compile(definition, root));

        assertAll(
                () -> assertThat(compiled.expandOrder()).containsExactly(1, 0),
                () -> assertThat(compiled.needsExpanded(0)).isTrue(),
                () -> assertThat(compiled.needsExpanded(1)).isTrue(),
                () -> assertThat(compiled.needsExpanded(2)).isFalse());
    }

    @Test
    @DisplayName("optional groups have independent paste adjacency and require the variadic argument")
    void compilesOptionalGroupsWithoutCrossBoundaryAdjacency() {
        final SourceUnit root = root("prefix ## __VA_OPT__(x) __VA_OPT__(y ## z)");
        final FunctionMacro definition = FunctionMacro.of(
                "M", List.of("x", "y", "z"), true, slice(MiniCpp.tokens(root)));
        final CompiledMacro compiled = required(compile(definition, root));
        final List<CompiledMacro.Item> firstGroup = compiled.items().get(2).groupItems();
        final List<CompiledMacro.Item> secondGroup = compiled.items().get(3).groupItems();

        assertAll(
                () -> assertThat(compiled.items()).extracting(CompiledMacro.Item::kind).containsExactly(
                        CompiledMacro.ItemKind.TOKEN,
                        CompiledMacro.ItemKind.PASTE,
                        CompiledMacro.ItemKind.GROUP,
                        CompiledMacro.ItemKind.GROUP),
                () -> assertThat(firstGroup).extracting(CompiledMacro.Item::kind)
                        .containsExactly(CompiledMacro.ItemKind.PARAMETER),
                () -> assertThat(secondGroup).extracting(CompiledMacro.Item::kind).containsExactly(
                        CompiledMacro.ItemKind.PARAMETER,
                        CompiledMacro.ItemKind.PASTE,
                        CompiledMacro.ItemKind.PARAMETER),
                () -> assertThat(compiled.needsExpanded(0)).isTrue(),
                () -> assertThat(compiled.needsExpanded(1)).isFalse(),
                () -> assertThat(compiled.needsExpanded(2)).isFalse(),
                () -> assertThat(compiled.needsExpanded(3)).isTrue(),
                () -> assertThat(compiled.expandOrder()).containsExactly(0, 3));
    }

    @Test
    @DisplayName("stringize absorbs parameters and optional groups")
    void compilesStringizeOperations() {
        final SourceUnit root = root("# value # __VA_OPT__(value)");
        final FunctionMacro definition = FunctionMacro.of(
                "M", List.of("value"), true, slice(MiniCpp.tokens(root)));
        final CompiledMacro compiled = required(compile(definition, root));

        assertThat(compiled.items()).extracting(CompiledMacro.Item::kind).containsExactly(
                CompiledMacro.ItemKind.STRINGIZE,
                CompiledMacro.ItemKind.STRINGIZE_GROUP);
    }

    @Test
    @DisplayName("configuration-dependent errors report their first precise anchors")
    void reportsFirstDefinitionErrorsAtPreciseAnchors() {
        assertBodyError("__VA_ARGS__", false, PreprocessCodes.VARIADIC_NAME_MISUSE, 0, 11);
        assertBodyError("# + value", false, PreprocessCodes.STRINGIZE_WITHOUT_PARAMETER, 0, 1);
        assertBodyError("value ##", false, PreprocessCodes.PASTE_AT_BODY_EDGE, 6, 8);
        assertBodyError("__VA_OPT__ value", true, PreprocessCodes.MALFORMED_OPTIONAL_GROUP, 0, 10);
        assertBodyError("__VA_OPT__((__VA_OPT__(value)))", true,
                PreprocessCodes.NESTED_OPTIONAL_GROUP, 12, 22);
        assertBodyError("__VA_OPT__(## value)", true, PreprocessCodes.PASTE_AT_BODY_EDGE, 11, 13);
    }

    @Test
    @DisplayName("reserved parameter names use a live definition span then the fallback")
    void reservedParameterUsesDefinitionOrFallbackAnchor() {
        final SourceUnit root = root("value");
        final TokenSlice body = slice(MiniCpp.tokens(root));
        final Span definitionSpan = root.span(1, 3);
        final FunctionMacro withDefinition = new FunctionMacro(
                "M", List.of("__VA_ARGS__"), true, body, definitionSpan, HygieneMode.NONE);
        final Outcome anchored = compile(withDefinition, root);

        final TokenBuffer foreignTokens = MiniCpp.tokens("value");
        final FunctionMacro withForeignDefinition = new FunctionMacro(
                "M", List.of("__VA_ARGS__"), true, slice(foreignTokens),
                Span.of(99, 0, 1), HygieneMode.NONE);
        final Outcome fallback = compile(withForeignDefinition, root);

        assertAll(
                () -> assertThat(only(anchored).anchorSpan()).isEqualTo(definitionSpan),
                () -> assertThat(only(fallback).anchorSpan()).isEqualTo(root.span()));
    }

    @Test
    @DisplayName("foreign bodies receive active synthetic spellings with exact offsets")
    void materializesForeignBodiesInActiveLineage() {
        final SourceUnit root = root("call");
        final TokenBuffer foreignTokens = MiniCpp.tokens("left  + right");
        final ObjectMacro definition = ObjectMacro.of("M", slice(foreignTokens));
        final CompiledMacro first = required(compile(definition, root));
        final CompiledMacro second = required(compile(definition, root));
        final SourceUnit synthetic = first.body().getFirst().spellingUnit();

        assertAll(
                () -> assertThat(synthetic.map()).isSameAs(root.map()),
                () -> assertThat(synthetic).isNotSameAs(foreignTokens.unit()),
                () -> assertThat(synthetic.text().asString()).isEqualTo(definition.body().text()),
                () -> assertThat(first.body()).extracting(token -> token.spellingUnit().text().slice(
                                token.spellingStart(), token.spellingEnd()))
                        .containsExactly("left", "+", "right"),
                () -> assertThat(second.body().getFirst().spellingUnit()).isSameAs(synthetic));
    }

    /**
     * Asserts one function-like body error and its body-spelling anchor.
     *
     * @param text replacement-list text
     * @param variadic whether the macro is variadic
     * @param code expected diagnostic code
     * @param start expected anchor start
     * @param end expected anchor end
     */
    private static void assertBodyError(@NotNull final String text,
            final boolean variadic,
            @NotNull final DiagnosticCode code,
            final int start,
            final int end) {
        final SourceUnit root = root(text);
        final FunctionMacro definition = FunctionMacro.of(
                "M", List.of("value"), variadic, slice(MiniCpp.tokens(root)));
        final Outcome outcome = compile(definition, root);
        final Diagnostic diagnostic = only(outcome);

        assertAll(
                () -> assertThat(outcome.compiled()).isNull(),
                () -> assertThat(diagnostic.code()).isEqualTo(code),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(root.span(start, end)));
    }

    /**
     * Compiles one definition against the supplied active lineage.
     *
     * @param definition macro definition
     * @param root active root unit
     * @return compiled value and finished diagnostics
     */
    @NotNull
    private static Outcome compile(@NotNull final MacroDefinition definition,
            @NotNull final SourceUnit root) {
        final Diagnostics diagnostics = Diagnostics.create();
        final AtomicInteger sequences = new AtomicInteger(17);
        final CompiledMacro compiled = MacroCompiler.compile(
                definition, CONFIG, root.map(), diagnostics, root.span(), sequences::getAndIncrement);
        return new Outcome(compiled, diagnostics.finish());
    }

    /**
     * Requires a successful compilation.
     *
     * @param outcome compilation outcome
     * @return compiled macro
     */
    @NotNull
    private static CompiledMacro required(@NotNull final Outcome outcome) {
        assertThat(outcome.diagnostics()).isEmpty();
        assertThat(outcome.compiled()).isNotNull();
        return outcome.compiled();
    }

    /**
     * Returns the sole reported diagnostic.
     *
     * @param outcome compilation outcome
     * @return sole diagnostic
     */
    @NotNull
    private static Diagnostic only(@NotNull final Outcome outcome) {
        assertThat(outcome.diagnostics().all()).hasSize(1);
        return outcome.diagnostics().all().getFirst();
    }

    /**
     * Creates one active standalone source root.
     *
     * @param text source contents
     * @return live root unit
     */
    @NotNull
    private static SourceUnit root(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("active.c", text));
    }

    /**
     * Selects every non-EOF token in one buffer.
     *
     * @param tokens token buffer
     * @return complete replacement-list slice
     */
    @NotNull
    private static TokenSlice slice(@NotNull final TokenBuffer tokens) {
        return TokenSlice.of(tokens, 0, tokens.size() - 1);
    }

    /**
     * Creates the fixture's complete token-engine configuration.
     *
     * @return immutable configuration
     */
    @NotNull
    private static TokenEngineConfig config() {
        return new TokenEngineConfig(
                MiniCpp.VOCABULARY,
                MiniCpp.LEXER,
                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)),
                new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)),
                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA),
                PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY),
                StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))),
                "__VA_ARGS__",
                "__VA_OPT__",
                "defined",
                List.of(),
                LexOptions.defaults(),
                PreprocessLimits.defaults(),
                ProvenanceDetail.FULL,
                OverflowAction.ABORT);
    }

    /**
     * Couples one nullable compiled value to its diagnostic batch.
     *
     * @param compiled compiled value, or {@code null}
     * @param diagnostics finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@Nullable CompiledMacro compiled, @NotNull DiagnosticList diagnostics) {
    }
}
