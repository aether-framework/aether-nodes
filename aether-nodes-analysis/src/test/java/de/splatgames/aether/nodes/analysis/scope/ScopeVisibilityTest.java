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

package de.splatgames.aether.nodes.analysis.scope;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Visibility;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.FUNCTION;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies visibility filtering and denial ordering during scope resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeVisibilityTest {

    @Test
    @DisplayName("a denied nearer declaration neither wins nor shadows an accessible parent")
    void skipsDeniedNearerDeclaration() {
        final ScopeFixtures.Sym rootX = symbol("x", VALUE, "root");
        final Scope<ScopeFixtures.Sym> root = Scope.root();
        root.declare(rootX);
        root.freeze();
        final ScopeFixtures.Sym middleX = symbol("x", VALUE, "middle");
        final Scope<ScopeFixtures.Sym> middle = root.child();
        middle.declare(middleX);
        middle.freeze();
        final ScopeFixtures.Sym childX = symbol("x", VALUE, "child");
        final Scope<ScopeFixtures.Sym> child = middle.child();
        child.declare(childX);
        child.freeze();
        final List<String> calls = new ArrayList<>();
        final Visibility<ScopeFixtures.Sym> visibility = candidate -> {
            calls.add(candidate.tag());
            return candidate == childX ? "it is private" : null;
        };

        final Resolution<ScopeFixtures.Sym> result = child.resolve(Name.of("x"), VALUE, 0, visibility);

        assertAll(
                () -> assertThat(result).isEqualTo(new Resolution.Found<>(middleX)),
                () -> assertThat(calls).containsExactly("child", "middle"));
    }

    @Test
    @DisplayName("the first denial is returned when every matching declaration is inaccessible")
    void returnsFirstDenial() {
        final ScopeFixtures.Sym parentX = symbol("x", VALUE, "parent");
        final ScopeFixtures.Sym childX = symbol("x", VALUE, "child");
        final Scope<ScopeFixtures.Sym> parent = Scope.root();
        parent.declare(parentX);
        parent.freeze();
        final Scope<ScopeFixtures.Sym> child = parent.child();
        child.declare(childX);
        child.freeze();
        final List<String> calls = new ArrayList<>();
        final Visibility<ScopeFixtures.Sym> visibility = candidate -> {
            calls.add(candidate.tag());
            return "denied " + candidate.tag();
        };

        final Resolution<ScopeFixtures.Sym> result = child.resolve(Name.of("x"), VALUE, 0, visibility);

        assertAll(
                () -> assertThat(result).isEqualTo(new Resolution.Inaccessible<>(childX, "denied child")),
                () -> assertThat(calls).containsExactly("child", "parent"));
    }

    @Test
    @DisplayName("an overload set contains only accessible declarations in declaration order")
    void filtersOverloadSet() {
        final ScopeFixtures.Sym first = symbol("f", FUNCTION, "first");
        final ScopeFixtures.Sym denied = symbol("f", FUNCTION, "denied");
        final ScopeFixtures.Sym third = symbol("f", FUNCTION, "third");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(first);
        scope.declare(denied);
        scope.declare(third);
        scope.freeze();
        final List<String> calls = new ArrayList<>();
        final Visibility<ScopeFixtures.Sym> visibility = candidate -> {
            calls.add(candidate.tag());
            return candidate == denied ? "it is hidden" : null;
        };

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("f"), FUNCTION, 0, visibility);

        assertAll(
                () -> assertThat(result).isEqualTo(new Resolution.Overloaded<>(List.of(first, third))),
                () -> assertThat(calls).containsExactly("first", "denied", "third"));
    }

    @Test
    @DisplayName("one accessible overload is returned as a single found declaration")
    void reducesFilteredOverloadSetToFound() {
        final ScopeFixtures.Sym first = symbol("f", FUNCTION, "first");
        final ScopeFixtures.Sym second = symbol("f", FUNCTION, "second");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(first);
        scope.declare(second);
        scope.freeze();

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(
                Name.of("f"), FUNCTION, 0, candidate -> candidate == first ? null : "it is hidden");

        assertThat(result).isEqualTo(new Resolution.Found<>(first));
    }

    @Test
    @DisplayName("an empty denial names a lambda deterministically")
    void rejectsEmptyDenialFromLambda() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(symbol("x", VALUE, "x"));
        scope.freeze();

        assertThatThrownBy(() -> scope.resolve(Name.of("x"), VALUE, 0, candidate -> ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("visibility lambda returned an empty denial for x");
    }

    @Test
    @DisplayName("an empty denial names a named visibility implementation")
    void rejectsEmptyDenialFromNamedPolicy() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(symbol("x", VALUE, "x"));
        scope.freeze();

        assertThatThrownBy(() -> scope.resolve(Name.of("x"), VALUE, 0, new EmptyVisibility()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(EmptyVisibility.class.getName())
                .hasMessageContaining("returned an empty denial for x");
    }

    /**
     * Named invalid visibility fixture for deterministic implementation descriptions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EmptyVisibility implements Visibility<ScopeFixtures.Sym> {

        /**
         * Returns a deliberately invalid empty denial.
         *
         * @param symbol the ignored symbol
         * @return an empty denial
         */
        @Nullable
        @Override
        public String denial(@NotNull final ScopeFixtures.Sym symbol) {
            return "";
        }
    }
}
