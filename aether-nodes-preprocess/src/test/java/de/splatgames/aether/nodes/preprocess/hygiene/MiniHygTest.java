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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies observable name resolution through hygienic token-engine expansions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniHygTest {

    @Test
    @DisplayName("mixed-site swap avoids capturing the caller local while unhygienic expansion captures it")
    void mixedSiteSwapAvoidsCapture() {
        final FunctionMacro swap = function(
                "swap",
                List.of("a", "b"),
                "{ let tmp = a; a = b; b = tmp; println; }",
                HygieneMode.MIXED_SITE);
        final MiniCpp.Run run = MiniCpp.run(
                "fn println; let tmp = 1; let x = 2; swap(tmp, x);",
                MacroTable.of(List.of(swap)));
        final ExpandedTokens output = run.output();
        final HygieneTable table = HygieneTable.create(output.sources());
        final Hygiene mixed = HygienePolicy.mixedSite(
                table,
                namespace -> namespace == MiniHyg.Namespace.LOCAL);

        assertAll(
                () -> assertThat(MiniCpp.spellings(output)).isEqualTo(
                        "fn println ; let tmp = 1 ; let x = 2 ; { let tmp = tmp ; tmp = x ; x = tmp ; println ; } ;"),
                () -> assertThat(MiniHyg.resolve(output, table, mixed)).containsExactlyEntriesOf(new TreeMap<>(Map.of(
                        17, 4,
                        19, 4,
                        21, 9,
                        23, 9,
                        25, 15,
                        27, 1))),
                () -> assertThat(MiniHyg.resolve(output, table, Hygiene.NONE))
                        .containsExactlyEntriesOf(new TreeMap<>(Map.of(
                                17, 4,
                                19, 15,
                                21, 9,
                                23, 9,
                                25, 15,
                                27, 1))));
    }

    @Test
    @DisplayName("declarations and references from distinct mixed-site expansions do not bind")
    void separatesMixedSiteExpansionContexts() {
        final ObjectMacro define = object("DEFX", "let x = 1;", HygieneMode.MIXED_SITE);
        final ObjectMacro use = object("USEX", "x;", HygieneMode.MIXED_SITE);
        final MiniCpp.Run run = MiniCpp.run("DEFX USEX", MacroTable.of(List.of(define, use)));
        final HygieneTable table = HygieneTable.create(run.output().sources());
        final Hygiene mixed = HygienePolicy.mixedSite(
                table,
                namespace -> namespace == MiniHyg.Namespace.LOCAL);

        assertAll(
                () -> assertThat(MiniHyg.resolve(run.output(), table, mixed)).containsValue(-1),
                () -> assertThat(MiniHyg.resolve(run.output(), table, Hygiene.NONE).values())
                        .allMatch(index -> index >= 0));
    }

    @Test
    @DisplayName("definition-site items stay inside their expansion while call-site items enter the caller namespace")
    void documentsMissingItemAdjustment() {
        final ObjectMacro definitionSite = object("MKFN", "fn helper;", HygieneMode.DEF_SITE);
        final MiniCpp.Run hidden = MiniCpp.run("MKFN helper;", MacroTable.of(List.of(definitionSite)));
        final HygieneTable hiddenTable = HygieneTable.create(hidden.output().sources());
        final Hygiene hiddenPolicy = HygienePolicy.mixedSite(
                hiddenTable,
                namespace -> namespace == MiniHyg.Namespace.LOCAL);

        final ObjectMacro callSite = object("MKFN", "fn helper;", HygieneMode.CALL_SITE);
        final MiniCpp.Run visible = MiniCpp.run("MKFN helper;", MacroTable.of(List.of(callSite)));
        final HygieneTable visibleTable = HygieneTable.create(visible.output().sources());
        final Hygiene visiblePolicy = HygienePolicy.mixedSite(
                visibleTable,
                namespace -> namespace == MiniHyg.Namespace.LOCAL);

        assertAll(
                () -> assertThat(MiniHyg.resolve(hidden.output(), hiddenTable, hiddenPolicy)).containsValue(-1),
                () -> assertThat(MiniHyg.resolve(visible.output(), visibleTable, visiblePolicy).values())
                        .allMatch(index -> index >= 0));
    }

    @Test
    @DisplayName("the no-hygiene singleton is stable while factory policies are distinct and preserve root")
    void distinguishesOptionalHygieneInstances() {
        final Hygiene firstRead = Hygiene.NONE;
        final Hygiene secondRead = Hygiene.NONE;
        final HygieneTable table = HygieneTable.create(de.splatgames.aether.nodes.source.SourceMap.create());
        final Hygiene marks = HygienePolicy.marks(table, namespace -> ContextNormalization.EXACT);
        final Hygiene mixed = HygienePolicy.mixedSite(
                table,
                namespace -> namespace == MiniHyg.Namespace.LOCAL);

        assertAll(
                () -> assertThat(firstRead).isSameAs(secondRead),
                () -> assertThat(marks).isNotSameAs(Hygiene.NONE),
                () -> assertThat(mixed).isNotSameAs(Hygiene.NONE),
                () -> assertThat(marks).isNotSameAs(mixed),
                () -> assertThat(marks.normalize(SyntaxContext.ROOT, MiniHyg.Namespace.LOCAL))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(mixed.normalize(SyntaxContext.ROOT, MiniHyg.Namespace.ITEM))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(mixed.normalize(SyntaxContext.ROOT, "x")).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(mixed.normalize(SyntaxContext.ROOT, new Object()))
                        .isEqualTo(SyntaxContext.ROOT));
    }

    /**
     * Creates a function-like macro from fixture tokens.
     *
     * @param name macro name
     * @param parameters positional parameter names
     * @param body replacement text
     * @param mode hygiene mode
     * @return the immutable macro definition
     */
    @NotNull
    private static FunctionMacro function(@NotNull final String name,
            @NotNull final List<String> parameters,
            @NotNull final String body,
            @NotNull final HygieneMode mode) {
        final TokenBuffer tokens = MiniCpp.tokens(body);
        return new FunctionMacro(
                name,
                parameters,
                false,
                TokenSlice.of(tokens, 0, tokens.size() - 1),
                null,
                mode);
    }

    /**
     * Creates an object-like macro from fixture tokens.
     *
     * @param name macro name
     * @param body replacement text
     * @param mode hygiene mode
     * @return the immutable macro definition
     */
    @NotNull
    private static ObjectMacro object(@NotNull final String name,
            @NotNull final String body,
            @NotNull final HygieneMode mode) {
        final TokenBuffer tokens = MiniCpp.tokens(body);
        return new ObjectMacro(name, TokenSlice.of(tokens, 0, tokens.size() - 1), null, mode);
    }
}
