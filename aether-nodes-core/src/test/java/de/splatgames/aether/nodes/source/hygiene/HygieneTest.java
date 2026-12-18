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

package de.splatgames.aether.nodes.source.hygiene;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the reserved root context and identity-stable no-hygiene hook.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTest {

    /**
     * Namespace values used to prove that no-hygiene ignores non-null namespace identity.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Namespace {

        /**
         * One arbitrary name namespace.
         */
        VALUE
    }

    @Test
    @DisplayName("no hygiene maps every integer context to root")
    void normalizesEveryContextToRoot() {
        assertAll(
                () -> assertThat(SyntaxContext.ROOT).isZero(),
                () -> assertThat(Hygiene.NONE.normalize(7, "ns")).isZero(),
                () -> assertThat(Hygiene.NONE.normalize(-3, Namespace.VALUE)).isZero(),
                () -> assertThat(Hygiene.NONE.toString()).isEqualTo("Hygiene.NONE"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Hygiene.NONE.normalize(0, null))
                        .withMessage("namespace"));
    }

    @Test
    @DisplayName("identity comparison selects no-hygiene and custom normalization paths")
    void supportsIdentityFastPath() {
        final Hygiene exact = (final int context, @NotNull final Object namespace) -> context;

        assertAll(
                () -> assertThat(bindingContext(Hygiene.NONE, 7, "value")).isZero(),
                () -> assertThat(bindingContext(exact, 7, "value")).isEqualTo(7));
    }

    /**
     * Mirrors the documented identity fast path used by consumers.
     *
     * @param hygiene the normalization hook
     * @param context the syntax context
     * @param namespace the language namespace
     * @return the selected binding context
     */
    @SuppressWarnings("ReferenceEquality")
    private static int bindingContext(@NotNull final Hygiene hygiene, final int context,
                                      @NotNull final Object namespace) {
        return hygiene == Hygiene.NONE ? SyntaxContext.ROOT : hygiene.normalize(context, namespace);
    }
}
