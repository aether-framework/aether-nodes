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

package de.splatgames.aether.nodes.syntax.view;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies both observable directions of a view-union class-initialization cycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ViewInitializationOrderTest {

    @Test
    @DisplayName("initializing a union first lets a leaf observe the union's temporary null value")
    void unionFirstExposesTemporaryNullToLeaf() {
        final ViewType<UnionFirstItem> type = UnionFirstItem.TYPE;

        assertAll(
                () -> assertThat(type).isNotNull(),
                () -> assertThat(UnionFirstSection.OBSERVED_UNION).isNull());
    }

    @Test
    @DisplayName("initializing a leaf first rejects its null union alternative with the rule and index")
    void leafFirstFailsWithActionableCause() {
        final Throwable failure = catchThrowable(() -> Objects.requireNonNull(LeafFirstEntry.OBSERVED_UNION));

        assertThat(failure).isInstanceOf(ExceptionInInitializerError.class);
        assertThat(failure.getCause())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("alternative 1 is null")
                .hasMessageContaining("class is initializing");
    }

    /**
     * Represents the union initialized before either of its leaf records.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface UnionFirstItem extends AstView permits UnionFirstSection, UnionFirstEntry {

        /**
         * Union whose initialization triggers both leaf constants.
         */
        @NotNull
        ViewType<UnionFirstItem> TYPE = ViewType.union(UnionFirstSection.TYPE, UnionFirstEntry.TYPE);
    }

    /**
     * Reads its owning union before publishing its own leaf descriptor.
     *
     * @param syntax the unused node component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnionFirstSection(@NotNull SyntaxNode syntax) implements UnionFirstItem {

        /**
         * Value observed while the owning interface remains under initialization.
         */
        @Nullable
        private static final ViewType<UnionFirstItem> OBSERVED_UNION = UnionFirstItem.TYPE;

        /**
         * Leaf descriptor evaluated after the cyclic read.
         */
        @NotNull
        private static final ViewType<UnionFirstSection> TYPE =
                ViewType.of(ViewFixtures.SECTION, UnionFirstSection::new);

        /**
         * Rejects a null component if the test type is instantiated.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private UnionFirstSection {
            Objects.requireNonNull(syntax, "syntax");
        }
    }

    /**
     * Supplies the second union-first leaf descriptor without reading the union.
     *
     * @param syntax the unused node component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UnionFirstEntry(@NotNull SyntaxNode syntax) implements UnionFirstItem {

        /**
         * Second leaf descriptor.
         */
        @NotNull
        private static final ViewType<UnionFirstEntry> TYPE =
                ViewType.of(ViewFixtures.ENTRY, UnionFirstEntry::new);

        /**
         * Rejects a null component if the test type is instantiated.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private UnionFirstEntry {
            Objects.requireNonNull(syntax, "syntax");
        }
    }

    /**
     * Represents the union reached while one of its leaf records is initializing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface LeafFirstItem extends AstView permits LeafFirstSection, LeafFirstEntry {

        /**
         * Union whose second leaf is still at its default null value.
         */
        @NotNull
        ViewType<LeafFirstItem> TYPE = ViewType.union(LeafFirstSection.TYPE, LeafFirstEntry.TYPE);
    }

    /**
     * Supplies an already initialized first alternative for the leaf-first cycle.
     *
     * @param syntax the unused node component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LeafFirstSection(@NotNull SyntaxNode syntax) implements LeafFirstItem {

        /**
         * First alternative initialized without reading the union.
         */
        @NotNull
        private static final ViewType<LeafFirstSection> TYPE =
                ViewType.of(ViewFixtures.SECTION, LeafFirstSection::new);

        /**
         * Rejects a null component if the test type is instantiated.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LeafFirstSection {
            Objects.requireNonNull(syntax, "syntax");
        }
    }

    /**
     * Reads its owning union before publishing the union's second leaf descriptor.
     *
     * @param syntax the unused node component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LeafFirstEntry(@NotNull SyntaxNode syntax) implements LeafFirstItem {

        /**
         * Read that starts the cycle while the following descriptor is still null.
         */
        @NotNull
        private static final ViewType<LeafFirstItem> OBSERVED_UNION = LeafFirstItem.TYPE;

        /**
         * Second alternative left at its default value during the cyclic read.
         */
        @NotNull
        private static final ViewType<LeafFirstEntry> TYPE =
                ViewType.of(ViewFixtures.ENTRY, LeafFirstEntry::new);

        /**
         * Rejects a null component if the test type is instantiated.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LeafFirstEntry {
            Objects.requireNonNull(syntax, "syntax");
        }
    }
}
