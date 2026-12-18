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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.IDENTITY;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.FUNCTION;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards scope lookup complexity and iterative parent traversal at adversarial scale.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeScaleTest {

    /**
     * Number of declarations used by context and overload guards.
     */
    private static final int LARGE_COUNT = 20_000;

    /**
     * Number of colliding names generated from fifteen binary pairs.
     */
    private static final int COLLIDING_NAME_COUNT = 32_768;

    /**
     * Number of nested scopes used by the small-stack traversal guard.
     */
    private static final int DEEP_SCOPE_COUNT = 10_000;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("many contexts sharing one name retain constant expected slot lookup")
    void resolvesManyContextsOfOneName() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root(IDENTITY);
        for (int context = 1; context <= LARGE_COUNT; context++) {
            scope.declare(symbol("tmp", VALUE, context, Integer.toString(context)));
        }
        scope.freeze();

        for (int context = 1; context <= LARGE_COUNT; context++) {
            final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("tmp"), VALUE, context);
            assertThat(result).isEqualTo(new Resolution.Found<>(
                    symbol("tmp", VALUE, context, Integer.toString(context))));
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("comparable name keys resist one shared string hash bucket")
    void resolvesCollidingNames() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        final List<ScopeFixtures.Sym> symbols = new ArrayList<>(COLLIDING_NAME_COUNT);
        for (int index = 0; index < COLLIDING_NAME_COUNT; index++) {
            final ScopeFixtures.Sym symbol = symbol(collidingName(index), VALUE, Integer.toString(index));
            symbols.add(symbol);
            scope.declare(symbol);
        }
        scope.freeze();

        for (final ScopeFixtures.Sym symbol : symbols) {
            assertThat(scope.resolve(symbol.name(), VALUE)).isEqualTo(new Resolution.Found<>(symbol));
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a large overload group retains every declaration in order")
    void resolvesLargeOverloadSet() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        final List<ScopeFixtures.Sym> expected = new ArrayList<>(LARGE_COUNT);
        for (int index = 0; index < LARGE_COUNT; index++) {
            final ScopeFixtures.Sym symbol = symbol("f", FUNCTION, Integer.toString(index));
            expected.add(symbol);
            scope.declare(symbol);
        }
        scope.freeze();

        final Resolution<ScopeFixtures.Sym> result = scope.resolve(Name.of("f"), FUNCTION);

        assertThat(result).isEqualTo(new Resolution.Overloaded<>(expected));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("deep scope operations remain iterative on a small stack")
    void traversesDeepScopeChainIteratively() throws Throwable {
        final ScopeFixtures.Sym rootSymbol = symbol("root", VALUE, "root");
        final Scope<ScopeFixtures.Sym> root = Scope.root();
        root.declare(rootSymbol);
        root.freeze();
        Scope<ScopeFixtures.Sym> deepest = root;
        for (int depth = 1; depth < DEEP_SCOPE_COUNT; depth++) {
            deepest = deepest.child().freeze();
        }
        final Scope<ScopeFixtures.Sym> target = deepest;
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(target.resolve(Name.of("root"), VALUE))
                        .isEqualTo(new Resolution.Found<>(rootSymbol));
                assertThat(target.visible(VALUE)).containsExactly(rootSymbol);
                assertThat(target.shadowedBy(rootSymbol)).containsExactly(rootSymbol);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "scope-small-stack", 256 * 1024);

        thread.start();
        thread.join(60_000);

        assertThat(thread.isAlive()).as("small-stack scope traversal finished").isFalse();
        rethrow(failure.get());
    }

    /**
     * Builds one of 32,768 distinct strings sharing Java's string hash.
     *
     * @param value the fifteen-bit pair selector
     * @return a thirty-character colliding name
     */
    @NotNull
    private static String collidingName(final int value) {
        final StringBuilder result = new StringBuilder(30);
        for (int bit = 0; bit < 15; bit++) {
            result.append((value & 1 << bit) == 0 ? "Aa" : "BB");
        }
        return result.toString();
    }

    /**
     * Rethrows a worker failure on the test thread.
     *
     * @param failure the captured failure, or {@code null}
     * @throws Throwable when the worker failed
     */
    private static void rethrow(@Nullable final Throwable failure) throws Throwable {
        if (failure != null) {
            throw failure;
        }
    }
}
