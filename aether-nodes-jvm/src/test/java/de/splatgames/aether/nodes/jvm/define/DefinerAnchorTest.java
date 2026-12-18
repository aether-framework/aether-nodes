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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.define.internal.anchor.FrameworkAnchor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lookup authority and empty-anchor validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefinerAnchorTest {

    @Test
    @DisplayName("the shared framework anchor is empty, final and in its dedicated package")
    void suppliesFrameworkAnchor() {
        final DefinerAnchor first = DefinerAnchor.framework();
        final DefinerAnchor second = DefinerAnchor.framework();
        final DefinerAnchor validated = DefinerAnchor.of(FrameworkAnchor.LOOKUP);

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.anchorClass()).isSameAs(FrameworkAnchor.class),
                () -> assertThat(first.packageName())
                        .isEqualTo("de.splatgames.aether.nodes.jvm.define.internal.anchor"),
                () -> assertThat(validated.anchorClass()).isSameAs(FrameworkAnchor.class),
                () -> assertThat(first.toString()).isEqualTo(
                        "DefinerAnchor[de.splatgames.aether.nodes.jvm.define.internal.anchor.FrameworkAnchor]"));
    }

    @Test
    @DisplayName("a language anchor keeps its lookup class and package")
    void acceptsEmptyFinalAnchor() {
        final DefinerAnchor anchor = DefineFixtures.anchor();

        assertAll(
                () -> assertThat(anchor.anchorClass().getName())
                        .isEqualTo("de.splatgames.aether.nodes.jvm.define.EmptyAnchor"),
                () -> assertThat(anchor.packageName()).isEqualTo("de.splatgames.aether.nodes.jvm.define"),
                () -> assertThat(anchor.toString()).isEqualTo(
                        "DefinerAnchor[de.splatgames.aether.nodes.jvm.define.EmptyAnchor]"));
    }

    @Test
    @DisplayName("null and reduced lookups are rejected before class-shape validation")
    void rejectsInsufficientLookups() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DefinerAnchor.of(null))
                        .withMessage("lookup"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DefinerAnchor.of(MethodHandles.publicLookup()))
                        .withMessageContaining("does not have full privilege access"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DefinerAnchor.of(DefineFixtures.anchor().lookup().dropLookupMode(
                                        MethodHandles.Lookup.PRIVATE)))
                        .withMessageContaining("does not have full privilege access"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DefinerAnchor.of(DefineFixtures.anchor().lookup().in(OtherEmptyAnchor.class)))
                        .withMessageContaining("does not have full privilege access"));
    }

    @Test
    @DisplayName("non-final anchors and anchors with methods are rejected")
    void rejectsUnsafeClassShapes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DefinerAnchor.of(NonFinalAnchor.LOOKUP))
                        .withMessageContaining("must be final"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DefinerAnchor.of(MethodAnchor.LOOKUP))
                        .withMessageContaining("must declare no methods"));
    }

    @Test
    @DisplayName("a nested anchor is rejected before it can grant nestmate access to its enclosing class")
    void rejectsNestedAnchor() {
        assertAll(
                () -> assertThat(NestHost.SECRET).isEqualTo("outer-private-secret"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DefinerAnchor.of(NestHost.NestedAnchor.LOOKUP))
                        .withMessageContaining("must be its own nest host"));
    }

    @Test
    @DisplayName("every anchor field must be a static final lookup")
    void rejectsUnsafeFields() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> DefinerAnchor.of(InstanceFieldAnchor.LOOKUP))
                        .withMessageContaining("static final MethodHandles.Lookup"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DefinerAnchor.of(IntegerFieldAnchor.LOOKUP))
                        .withMessageContaining("static final MethodHandles.Lookup"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> DefinerAnchor.of(MutableFieldAnchor.LOOKUP))
                        .withMessageContaining("static final MethodHandles.Lookup"));
    }

    /**
     * Holds a private enclosing-class member that a nested anchor must not authorize through {@code NESTMATE}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class NestHost {

        /**
         * Private state that must remain outside generated hidden-class authority.
         */
        @NotNull
        private static final String SECRET = "outer-private-secret";

        /**
         * Lexically nested candidate that shares {@link NestHost}'s nest host.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        static final class NestedAnchor {

            /**
             * Full lookup that would otherwise satisfy the field-shape rule.
             */
            @NotNull
            static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

            /**
             * Prevents construction of the nested candidate.
             */
            private NestedAnchor() {
            }
        }

        /**
         * Prevents construction of the enclosing nest host.
         */
        private NestHost() {
        }
    }

    /**
     * Supplies another valid shape used only to reduce the fixture lookup's modes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class OtherEmptyAnchor {

        /**
         * Prevents construction of the anchor.
         */
        private OtherEmptyAnchor() {
        }
    }

    /**
     * Violates the final-class requirement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static class NonFinalAnchor {

        /**
         * Full lookup used to reach class-shape validation.
         */
        @NotNull
        static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    }

    /**
     * Violates the no-declared-method requirement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class MethodAnchor {

        /**
         * Full lookup used to reach class-shape validation.
         */
        @NotNull
        static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

        /**
         * Declared method that makes the class unsafe as an anchor.
         */
        static void method() {
        }
    }

    /**
     * Violates the static-field requirement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class InstanceFieldAnchor {

        /**
         * Full lookup used to reach field validation.
         */
        @NotNull
        static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

        /**
         * Forbidden instance state.
         */
        @NotNull
        private final MethodHandles.Lookup instanceLookup = MethodHandles.lookup();
    }

    /**
     * Violates the lookup-field-type requirement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class IntegerFieldAnchor {

        /**
         * Full lookup used to reach field validation.
         */
        @NotNull
        static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

        /**
         * Forbidden non-lookup field.
         */
        private static final int VALUE = 1;
    }

    /**
     * Violates the final-field requirement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class MutableFieldAnchor {

        /**
         * Mutable lookup field rejected by validation.
         */
        @NotNull
        static MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    }
}
