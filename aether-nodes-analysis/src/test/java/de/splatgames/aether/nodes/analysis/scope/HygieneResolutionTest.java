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

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.BROKEN;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.IDENTITY;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.MACRO;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.TYPE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.TRANSPARENT_ITEMS;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-context normalization in scopes and persistent environments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneResolutionTest {

    @Test
    @DisplayName("identity hygiene separates declarations with equal names in distinct contexts")
    void separatesOpaqueContexts() {
        final ScopeFixtures.Sym user = symbol("tmp", MACRO, 0, "user");
        final ScopeFixtures.Sym generated = symbol("tmp", MACRO, 7, "generated");
        final Scope<ScopeFixtures.Sym> scope = Scope.root(IDENTITY);

        final Declared<ScopeFixtures.Sym> first = scope.declare(user);
        final Declared<ScopeFixtures.Sym> second = scope.declare(generated);
        scope.freeze();
        final Resolution<ScopeFixtures.Sym> missing = scope.resolve(Name.of("tmp"), MACRO, 3);

        assertAll(
                () -> assertThat(first).isEqualTo(new Declared.Ok<>(user, 0)),
                () -> assertThat(second).isEqualTo(new Declared.Ok<>(generated, 1)),
                () -> assertThat(scope.resolve(Name.of("tmp"), MACRO, 0))
                        .isEqualTo(new Resolution.Found<>(user)),
                () -> assertThat(scope.resolve(Name.of("tmp"), MACRO, 7))
                        .isEqualTo(new Resolution.Found<>(generated)),
                () -> assertThat(missing).isEqualTo(new Resolution.NotFound<>(Name.of("tmp"), List.of())));
    }

    @Test
    @DisplayName("identity hygiene separates equal environment bindings in distinct contexts")
    void separatesOpaqueEnvironmentContexts() {
        final ScopeFixtures.Sym user = symbol("tmp", MACRO, 0, "user");
        final ScopeFixtures.Sym generated = symbol("tmp", MACRO, 7, "generated");
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.<ScopeFixtures.Sym>empty(IDENTITY)
                .with(user)
                .with(generated);

        assertAll(
                () -> assertThat(environment.resolve(Name.of("tmp"), MACRO, 0))
                        .isEqualTo(new Resolution.Found<>(user)),
                () -> assertThat(environment.resolve(Name.of("tmp"), MACRO, 7))
                        .isEqualTo(new Resolution.Found<>(generated)),
                () -> assertThat(environment.resolve(Name.of("tmp"), MACRO, 3))
                        .isEqualTo(new Resolution.NotFound<>(Name.of("tmp"), List.of())));
    }

    @Test
    @DisplayName("transparent normalization turns distinct source contexts into duplicates")
    void mergesTransparentContexts() {
        final ScopeFixtures.Sym user = symbol("T", TYPE, 0, "user");
        final ScopeFixtures.Sym generated = symbol("T", TYPE, 7, "generated");
        final Scope<ScopeFixtures.Sym> scope = Scope.root(TRANSPARENT_ITEMS);

        final Declared<ScopeFixtures.Sym> first = scope.declare(user);
        final Declared<ScopeFixtures.Sym> second = scope.declare(generated);

        assertAll(
                () -> assertThat(first).isEqualTo(new Declared.Ok<>(user, 0)),
                () -> assertThat(second).isEqualTo(new Declared.Duplicate<>(generated, user)));
    }

    @Test
    @DisplayName("no hygiene merges equal names from distinct source contexts")
    void mergesDistinctContextsWithoutHygiene() {
        final ScopeFixtures.Sym rootContext = symbol("tmp", MACRO, 0, "root context");
        final ScopeFixtures.Sym generatedContext = symbol("tmp", MACRO, 7, "generated context");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();

        final Declared<ScopeFixtures.Sym> first = scope.declare(rootContext);
        final Declared<ScopeFixtures.Sym> second = scope.declare(generatedContext);

        assertAll(
                () -> assertThat(first).isEqualTo(new Declared.Ok<>(rootContext, 0)),
                () -> assertThat(second).isEqualTo(new Declared.Duplicate<>(generatedContext, rootContext)));
    }

    @Test
    @DisplayName("broken hygiene is rejected when it maps a root declaration or lookup away from root")
    void rejectsMovedRootContext() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root(BROKEN);
        final ScopeFixtures.Sym nonRoot = symbol("x", VALUE, 9, "non-root");
        final Declared<ScopeFixtures.Sym> accepted = scope.declare(nonRoot);
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.empty(BROKEN);
        scope.freeze();

        assertAll(
                () -> assertThat(accepted).isEqualTo(new Declared.Ok<>(nonRoot, 0)),
                () -> assertThatThrownBy(() -> Scope.<ScopeFixtures.Sym>root(BROKEN)
                                .declare(symbol("root", VALUE, 0, "root")))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("maps the root context to 5 in namespace VALUE"),
                () -> assertThatThrownBy(() -> scope.resolve(Name.of("x"), VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("maps the root context to 5 in namespace VALUE"),
                () -> assertThatThrownBy(() -> LexicalEnv.<ScopeFixtures.Sym>empty(BROKEN)
                                .with(symbol("root", VALUE, 0, "root")))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("maps the root context to 5 in namespace VALUE"),
                () -> assertThatThrownBy(() -> environment.resolve(Name.of("x"), VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("maps the root context to 5 in namespace VALUE"),
                () -> assertThatThrownBy(() -> environment.visible(VALUE, 0))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("maps the root context to 5 in namespace VALUE"));
    }

    @Test
    @DisplayName("environment visibility retains outer bindings from other normalized contexts")
    void listsEnvironmentAndOuterBindingsAcrossContexts() {
        final ScopeFixtures.Sym outerContextZero = symbol("x", VALUE, 0, "outer x0");
        final ScopeFixtures.Sym outerContextSeven = symbol("x", VALUE, 7, "outer x7");
        final Scope<ScopeFixtures.Sym> outer = Scope.root(IDENTITY);
        outer.declare(outerContextZero);
        outer.declare(outerContextSeven);
        outer.freeze();
        final ScopeFixtures.Sym environmentContextSeven = symbol("x", VALUE, 7, "environment x7");
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.over(outer).with(environmentContextSeven);

        assertThat(environment.visible(VALUE)).containsExactly(environmentContextSeven, outerContextZero);
    }

    @Test
    @DisplayName("no-hygiene scope and environment never read a symbol syntax context")
    void skipsSyntaxContextWithoutHygiene() {
        final ThrowingContextSymbol symbol = new ThrowingContextSymbol();
        final Scope<ThrowingContextSymbol> scope = Scope.root();
        final Declared<ThrowingContextSymbol> declared = scope.declare(symbol);
        scope.freeze();
        final LexicalEnv<ThrowingContextSymbol> environment = LexicalEnv.<ThrowingContextSymbol>empty().with(symbol);

        assertAll(
                () -> assertThat(declared).isEqualTo(new Declared.Ok<>(symbol, 0)),
                () -> assertThat(scope.resolve(Name.of("x"), VALUE, 42))
                        .isEqualTo(new Resolution.Found<>(symbol)),
                () -> assertThat(environment.resolve(Name.of("x"), VALUE, 42))
                        .isEqualTo(new Resolution.Found<>(symbol)));
    }

    /**
     * Symbol whose context accessor proves the no-hygiene fast path by throwing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingContextSymbol implements Symbol {

        /**
         * Returns the fixture name.
         *
         * @return {@code x}
         */
        @NotNull
        @Override
        public Name name() {
            return Name.of("x");
        }

        /**
         * Returns the fixture namespace.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return VALUE;
        }

        /**
         * Fails if no-hygiene declaration or lookup reads the context.
         *
         * @return no value
         * @throws AssertionError always
         */
        @Override
        public int syntaxContext() {
            throw new AssertionError("syntaxContext() must not be called");
        }
    }
}
