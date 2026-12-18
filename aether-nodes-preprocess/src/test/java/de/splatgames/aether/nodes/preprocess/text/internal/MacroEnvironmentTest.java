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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.text.ProceduralTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextEmitter;
import de.splatgames.aether.nodes.preprocess.text.TextInvocation;
import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies callback-scoped macro lookup, validated mutation, and lifecycle checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroEnvironmentTest {

    @Test
    @DisplayName("define replace find and undefine mutate the backing environment")
    void mutatesEnvironment() {
        final Map<String, TextMacro> values = new HashMap<>();
        final AtomicInteger mutations = new AtomicInteger();
        final MacroEnvironment environment = new MacroEnvironment(values, () -> true, mutations::incrementAndGet);
        final TextMacro first = TemplateTextMacro.of("X", "one");
        final TextMacro second = TemplateTextMacro.of("X", "two");

        final TextMacro absent = environment.define(first);
        final TextMacro replaced = environment.define(second);
        final boolean removed = environment.undefine("X");
        final boolean absentRemoval = environment.undefine("X");

        assertAll(
                () -> assertThat(absent).isNull(),
                () -> assertThat(replaced).isSameAs(first),
                () -> assertThat(removed).isTrue(),
                () -> assertThat(absentRemoval).isFalse(),
                () -> assertThat(environment.find("X")).isNull(),
                () -> assertThat(mutations).hasValue(3));
    }

    @Test
    @DisplayName("rejects names reported incorrectly by custom procedural macros")
    void validatesCustomMacroNames() {
        final MacroEnvironment environment = new MacroEnvironment(new HashMap<>(), () -> true, () -> { });

        assertThatIllegalArgumentException().isThrownBy(() -> environment.define(new InvalidMacro()));
    }

    @Test
    @DisplayName("every operation rejects a view after callback invalidation")
    void rejectsExpiredView() {
        final AtomicBoolean valid = new AtomicBoolean(true);
        final MacroEnvironment environment = new MacroEnvironment(new HashMap<>(), valid::get, () -> { });
        valid.set(false);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> environment.define(TemplateTextMacro.of("X", "x"))),
                () -> assertThatIllegalStateException().isThrownBy(() -> environment.undefine("X")),
                () -> assertThatIllegalStateException().isThrownBy(() -> environment.find("X")));
    }

    /**
     * Supplies an intentionally invalid reported name through the open procedural subtype.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InvalidMacro implements ProceduralTextMacro {

        /**
         * Creates the invalid-name fixture.
         */
        private InvalidMacro() {
        }

        /**
         * Returns a name outside the macro grammar.
         *
         * @return the invalid name
         */
        @NotNull
        @Override
        public String name() {
            return "9bad";
        }

        /**
         * Returns no definition provenance.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public Span definition() {
            return null;
        }

        /**
         * Emits no output when called outside this validation fixture.
         *
         * @param invocation the invocation
         * @param out the emitter
         * @return the successful result
         */
        @NotNull
        @Override
        public MacroResult expand(@NotNull final TextInvocation invocation,
                @NotNull final TextEmitter out) {
            return MacroResult.expanded();
        }
    }
}
