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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.PasteRule;
import de.splatgames.aether.nodes.preprocess.token.ProceduralMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies session-local macro environments, compilation caching, and callback validity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SessionScopeTest {

    @Test
    @DisplayName("unchanged builtin-free sessions preserve predefined table identity")
    void preservesUnchangedSnapshotIdentity() {
        final Fixture fixture = fixture(MiniCpp.table("A 1"), List.of());

        assertAll(
                () -> assertThat(fixture.scope().lookup("A"))
                        .isSameAs(fixture.predefined().find("A")),
                () -> assertThat(fixture.scope().snapshot()).isSameAs(fixture.predefined()),
                () -> assertThat(fixture.scope().nameId("A")).isZero(),
                () -> assertThat(fixture.scope().nameId("A")).isZero(),
                () -> assertThat(fixture.scope().nameId("B")).isOne());
    }

    @Test
    @DisplayName("predefined entries override equal-named builtins")
    void installsPredefinedAfterBuiltins() {
        final ProceduralMacro builtin = ProceduralMacro.objectLike(
                "A", (invocation, out) -> MacroResult.expanded());
        final MacroTable predefined = MiniCpp.table("A body");
        final Fixture fixture = fixture(predefined, List.of(builtin));

        assertAll(
                () -> assertThat(fixture.scope().lookup("A")).isSameAs(predefined.find("A")),
                () -> assertThat(fixture.scope().snapshot().find("A")).isSameAs(predefined.find("A")),
                () -> assertThat(fixture.scope().snapshot()).isNotSameAs(predefined));
    }

    @Test
    @DisplayName("equivalent replacement lists do not warn but differing lists do")
    void diagnosesOnlyNonEquivalentRedefinitions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "callback"));
        final ObjectMacro originalBody = (ObjectMacro) MiniCpp.tableIn(sources, "A x y").find("A");
        final ObjectMacro equivalentBody = (ObjectMacro) MiniCpp.tableIn(sources, "A x   y").find("A");
        final ObjectMacro differentBody = (ObjectMacro) MiniCpp.tableIn(sources, "A z").find("A");
        final ObjectMacro original = new ObjectMacro(
                "A", originalBody.body(), root.span(0, 1), HygieneMode.NONE);
        final ObjectMacro equivalent = new ObjectMacro(
                "A", equivalentBody.body(), root.span(2, 3), HygieneMode.NONE);
        final ObjectMacro different = new ObjectMacro(
                "A", differentBody.body(), root.span(4, 5), HygieneMode.NONE);
        final Diagnostics diagnostics = Diagnostics.create();
        final SessionScope scope = scope(sources, diagnostics, MacroTable.of(List.of(original)), List.of());
        scope.activate(root.span());

        final MacroDefinition first = scope.define(equivalent);
        final MacroDefinition second = scope.define(different);

        assertAll(
                () -> assertThat(first).isSameAs(original),
                () -> assertThat(second).isSameAs(equivalent),
                () -> assertThat(codes(diagnostics)).containsExactly("AN0440"),
                () -> assertThat(diagnostics.snapshot().all().getFirst().labels()).hasSize(2),
                () -> assertThat(scope.find("A")).isSameAs(different),
                () -> assertThat(scope.snapshot().find("A")).isSameAs(different));
    }

    @Test
    @DisplayName("invalid callback definitions are not installed")
    void rejectsInvalidDefinitionsBeforeReplacement() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "callback"));
        final MacroTable originalTable = MiniCpp.tableIn(sources, "A(x) x");
        final MacroDefinition original = originalTable.find("A");
        final MacroDefinition invalid = MiniCpp.tableIn(sources, "A(x) # nope").find("A");
        final Diagnostics diagnostics = Diagnostics.create();
        final SessionScope scope = scope(sources, diagnostics, originalTable, List.of());
        scope.activate(root.span());

        final MacroDefinition replaced = scope.define(invalid);

        assertAll(
                () -> assertThat(replaced).isNull(),
                () -> assertThat(scope.find("A")).isSameAs(original),
                () -> assertThat(codes(diagnostics)).containsExactly("AN0444"));
    }

    @Test
    @DisplayName("rejected compilation is memoized by definition identity")
    void memoizesRejectedCompilation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "BAD BAD"));
        final MacroDefinition invalid = MiniCpp.table("BAD(x) # nope").find("BAD");
        final Diagnostics diagnostics = Diagnostics.create();
        final SessionScope scope = scope(sources, diagnostics, MacroTable.empty(), List.of());

        assertAll(
                () -> assertThat(scope.compiled(invalid, root.span(0, 3))).isNull(),
                () -> assertThat(scope.compiled(invalid, root.span(4, 7))).isNull(),
                () -> assertThat(codes(diagnostics)).containsExactly("AN0444"));
    }

    @Test
    @DisplayName("callback scope operations reject use before activation and after invalidation")
    void confinesCallbackLifecycle() {
        final Fixture fixture = fixture(MacroTable.empty(), List.of());
        final SessionScope scope = fixture.scope();

        assertThatIllegalStateException().isThrownBy(() -> scope.find("A"));
        scope.activate(fixture.root().span());
        assertThat(scope.find("A")).isNull();
        assertThat(scope.undefine("A")).isFalse();
        scope.invalidate();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> scope.find("A")),
                () -> assertThatIllegalStateException().isThrownBy(() -> scope.undefine("A")),
                () -> assertThatIllegalStateException().isThrownBy(() -> scope.define(
                        (ObjectMacro) MiniCpp.table("A 1").find("A"))));
    }

    /**
     * Creates one full scope fixture in a new map.
     *
     * @param predefined predefined table
     * @param builtins configured builtins
     * @return scope fixture
     */
    @NotNull
    private static Fixture fixture(@NotNull final MacroTable predefined,
            @NotNull final List<ProceduralMacro> builtins) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "callback"));
        final Diagnostics diagnostics = Diagnostics.create();
        return new Fixture(root, diagnostics, predefined,
                scope(sources, diagnostics, predefined, builtins));
    }

    /**
     * Creates one session scope.
     *
     * @param sources active map
     * @param diagnostics diagnostic collector
     * @param predefined predefined table
     * @param builtins configured builtins
     * @return new session scope
     */
    @NotNull
    private static SessionScope scope(@NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final MacroTable predefined,
            @NotNull final List<ProceduralMacro> builtins) {
        final AtomicInteger sequences = new AtomicInteger();
        return new SessionScope(config(builtins), sources, diagnostics, predefined,
                sequences::getAndIncrement, Cancellation.NONE);
    }

    /**
     * Creates one complete internal engine configuration.
     *
     * @param builtins configured builtins
     * @return immutable configuration
     */
    @NotNull
    private static TokenEngineConfig config(@NotNull final List<ProceduralMacro> builtins) {
        final KindSet stringKinds = KindSet.of(
                MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR));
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
                StringizeRule.cStyle(stringKinds),
                "__VA_ARGS__", "__VA_OPT__", "defined", builtins,
                LexOptions.defaults(), PreprocessLimits.defaults(),
                ProvenanceDetail.FULL, OverflowAction.ABORT);
    }

    /**
     * Returns diagnostic code ids.
     *
     * @param diagnostics source collector
     * @return ordered code ids
     */
    @NotNull
    private static List<String> codes(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().stream()
                .map(Diagnostic::code)
                .map(code -> code == null ? "" : code.id())
                .toList();
    }

    /**
     * Holds one session-scope fixture.
     *
     * @param root callback anchor unit
     * @param diagnostics diagnostics collector
     * @param predefined predefined table
     * @param scope tested scope
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull SourceUnit root,
            @NotNull Diagnostics diagnostics,
            @NotNull MacroTable predefined,
            @NotNull SessionScope scope) {
    }
}
