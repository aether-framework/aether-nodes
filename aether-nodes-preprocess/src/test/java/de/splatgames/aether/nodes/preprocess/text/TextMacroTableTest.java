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

import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable macro table ordering, lookup, copies, and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextMacroTableTest {

    @Test
    @DisplayName("bulk construction sorts names by String order")
    void sortsBulkInput() {
        final TemplateTextMacro lower = TemplateTextMacro.of("a", "1");
        final TemplateTextMacro upper = TemplateTextMacro.of("B", "2");
        final TextMacroTable table = TextMacroTable.of(List.of(lower, upper));

        assertAll(
                () -> assertThat(table.names()).containsExactly("B", "a"),
                () -> assertThat(table.macros()).containsExactly(upper, lower),
                () -> assertThat(table.find("a")).isSameAs(lower),
                () -> assertThat(table.find("A")).isNull());
    }

    @Test
    @DisplayName("with replaces by name and without absent returns the same table")
    void copiesForUpdates() {
        final TextMacroTable original = TextMacroTable.of(List.of(TemplateTextMacro.of("A", "1")));
        final TemplateTextMacro replacement = TemplateTextMacro.of("A", "2");
        final TextMacroTable replaced = original.with(replacement);

        assertAll(
                () -> assertThat(replaced).isNotSameAs(original),
                () -> assertThat(replaced.find("A")).isSameAs(replacement),
                () -> assertThat(original.find("A")).isNotSameAs(replacement),
                () -> assertThat(original.without("B")).isSameAs(original),
                () -> assertThat(replaced.without("A")).isSameAs(TextMacroTable.empty()));
    }

    @Test
    @DisplayName("duplicate bulk names are rejected")
    void rejectsDuplicates() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TextMacroTable.of(List.of(
                        TemplateTextMacro.of("A", "1"),
                        TemplateTextMacro.of("A", "2"))));
    }

    @Test
    @DisplayName("binary search finds entries in a thousand-element table")
    void findsLargeSortedInput() {
        final ArrayList<TextMacro> macros = new ArrayList<>();
        for (int index = 0; index < 1_000; index++) {
            macros.add(TemplateTextMacro.of("N" + index, "v"));
        }
        final TextMacroTable table = TextMacroTable.of(macros);

        assertAll(
                () -> assertThat(table.size()).isEqualTo(1_000),
                () -> assertThat(table.find("N0")).isNotNull(),
                () -> assertThat(table.find("N500")).isNotNull(),
                () -> assertThat(table.find("N999")).isNotNull());
    }

    @Test
    @DisplayName("equality and hashing distinguish one changed body")
    void hashesChangedBodiesApart() {
        final TextMacroTable one = TextMacroTable.of(List.of(TemplateTextMacro.of("A", "1")));
        final TextMacroTable two = TextMacroTable.of(List.of(TemplateTextMacro.of("A", "2")));

        assertAll(
                () -> assertThat(one).isNotEqualTo(two),
                () -> assertThat(one.hashCode()).isNotEqualTo(two.hashCode()),
                () -> assertThat(one.toString()).isEqualTo("TextMacroTable[size=1, names=[A]]"));
    }

    @Test
    @DisplayName("mapping names participate in equality even when custom macro equality is broad")
    void comparesMappingNamesExplicitly() {
        final TextMacroTable one = TextMacroTable.of(List.of(new BroadMacro("A")));
        final TextMacroTable two = TextMacroTable.of(List.of(new BroadMacro("B")));

        assertThat(one).isNotEqualTo(two);
    }

    /**
     * Supplies deliberately broad value equality to isolate table-key comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BroadMacro implements ProceduralTextMacro {

        /**
         * Stores the distinct mapping name.
         */
        @NotNull
        private final String name;

        /**
         * Creates one inert test macro.
         *
         * @param name the mapping name
         */
        private BroadMacro(@NotNull final String name) {
            this.name = name;
        }

        /**
         * Returns the mapping name.
         *
         * @return the exact name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns no definition provenance.
         *
         * @return always {@code null}
         */
        @Nullable
        @Override
        public Span definition() {
            return null;
        }

        /**
         * Produces an empty successful expansion.
         *
         * @param invocation the ignored invocation
         * @param out the ignored emitter
         * @return the shared success result
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final TextInvocation invocation,
                @NotNull final TextEmitter out) {
            return MacroResult.expanded();
        }

        /**
         * Deliberately treats every test macro as equal.
         *
         * @param other the candidate value
         * @return {@code true} for every {@link BroadMacro}
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof BroadMacro;
        }

        /**
         * Returns the deliberately shared test hash.
         *
         * @return always one
         */
        @Override
        public int hashCode() {
            return 1;
        }
    }
}
