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
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.IDENTITY;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.FUNCTION;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.TYPE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies persistent lexical environment construction, lookup and visibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexicalEnvTest {

    @Test
    @DisplayName("the no-hygiene empty environment is shared while outer environments remain distinct")
    void sharesOnlyTheDefaultEmptyEnvironment() {
        final LexicalEnv<ScopeFixtures.Sym> empty = LexicalEnv.empty();
        final LexicalEnv<ScopeFixtures.Sym> secondEmpty = LexicalEnv.empty();
        final LexicalEnv<ScopeFixtures.Sym> explicitNone = LexicalEnv.empty(Hygiene.NONE);
        final LexicalEnv<ScopeFixtures.Sym> activeOne = LexicalEnv.empty(IDENTITY);
        final LexicalEnv<ScopeFixtures.Sym> activeTwo = LexicalEnv.empty(IDENTITY);
        final Scope<ScopeFixtures.Sym> outer = Scope.<ScopeFixtures.Sym>root().freeze();
        final LexicalEnv<ScopeFixtures.Sym> overOne = LexicalEnv.over(outer);
        final LexicalEnv<ScopeFixtures.Sym> overTwo = LexicalEnv.over(outer);

        assertAll(
                () -> assertThat(empty).isSameAs(secondEmpty),
                () -> assertThat(explicitNone).isSameAs(empty),
                () -> assertThat(activeOne).isNotSameAs(activeTwo),
                () -> assertThat(overOne).isNotSameAs(overTwo),
                () -> assertThat(overOne).isNotEqualTo(overTwo),
                () -> assertThat(overOne.outer()).isSameAs(outer),
                () -> assertThat(overOne.hygiene()).isSameAs(outer.hygiene()),
                () -> assertThat(empty.outer()).isNull(),
                () -> assertThat(empty.depth()).isZero());
    }

    @Test
    @DisplayName("a newer non-overload binding shadows while overload bindings accumulate innermost first")
    void resolvesPersistentBindings() {
        final ScopeFixtures.Sym firstX = symbol("x", VALUE, "first x");
        final ScopeFixtures.Sym secondX = symbol("x", VALUE, "second x");
        final LexicalEnv<ScopeFixtures.Sym> values = LexicalEnv.<ScopeFixtures.Sym>empty()
                .with(firstX)
                .with(secondX);
        final ScopeFixtures.Sym firstF = symbol("f", FUNCTION, "first f");
        final ScopeFixtures.Sym secondF = symbol("f", FUNCTION, "second f");
        final LexicalEnv<ScopeFixtures.Sym> functions = LexicalEnv.<ScopeFixtures.Sym>empty()
                .with(firstF)
                .with(secondF);

        assertAll(
                () -> assertThat(values.resolve(Name.of("x"), VALUE))
                        .isEqualTo(new Resolution.Found<>(secondX)),
                () -> assertThat(functions.resolve(Name.of("f"), FUNCTION))
                        .isEqualTo(new Resolution.Overloaded<>(List.of(secondF, firstF))),
                () -> assertThat(values.depth()).isEqualTo(2),
                () -> assertThat(values.toString())
                        .isEqualTo("LexicalEnv[depth=2, innermost=x, outer=none]"));
    }

    @Test
    @DisplayName("environment overloads hide outer overloads while a miss falls back to the outer set")
    void resolvesAgainstOuterScope() {
        final ScopeFixtures.Sym outerOne = symbol("f", FUNCTION, "outer one");
        final ScopeFixtures.Sym outerTwo = symbol("f", FUNCTION, "outer two");
        final Scope<ScopeFixtures.Sym> outer = Scope.root();
        outer.declare(outerOne);
        outer.declare(outerTwo);
        outer.freeze();
        final ScopeFixtures.Sym localOne = symbol("f", FUNCTION, "local one");
        final ScopeFixtures.Sym localTwo = symbol("f", FUNCTION, "local two");
        final LexicalEnv<ScopeFixtures.Sym> local = LexicalEnv.over(outer).with(localOne).with(localTwo);
        final LexicalEnv<ScopeFixtures.Sym> noLocal = LexicalEnv.over(outer);

        assertAll(
                () -> assertThat(local.resolve(Name.of("f"), FUNCTION))
                        .isEqualTo(new Resolution.Overloaded<>(List.of(localTwo, localOne))),
                () -> assertThat(noLocal.resolve(Name.of("f"), FUNCTION))
                        .isEqualTo(new Resolution.Overloaded<>(List.of(outerOne, outerTwo))),
                () -> assertThat(local.visible(FUNCTION)).containsExactly(localTwo, localOne));
    }

    @Test
    @DisplayName("visible bindings obey name-context shadowing and context filtering")
    void listsVisibleBindings() {
        final ScopeFixtures.Sym rootX = symbol("x", VALUE, 0, "root x");
        final ScopeFixtures.Sym generatedX = symbol("x", VALUE, 7, "generated x");
        final ScopeFixtures.Sym y = symbol("y", VALUE, 0, "y");
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.<ScopeFixtures.Sym>empty(IDENTITY)
                .with(rootX)
                .with(generatedX)
                .with(y);

        assertAll(
                () -> assertThat(environment.visible(VALUE)).containsExactly(y, generatedX, rootX),
                () -> assertThat(environment.visible(VALUE, 0)).containsExactly(y, rootX),
                () -> assertThat(environment.visible(VALUE, 7)).containsExactly(generatedX));
    }

    @Test
    @DisplayName("missing suggestions combine environment and unshadowed outer declarations")
    void combinesMissingSuggestions() {
        final ScopeFixtures.Sym lengthy = symbol("lengthy", VALUE, "lengthy");
        final ScopeFixtures.Sym left = symbol("left", VALUE, "left");
        final Scope<ScopeFixtures.Sym> outer = Scope.root();
        outer.declare(lengthy);
        outer.declare(left);
        outer.freeze();
        final ScopeFixtures.Sym length = symbol("length", VALUE, "length");
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.over(outer).with(length);

        final Resolution<ScopeFixtures.Sym> result = environment.resolve(Name.of("lenght"), VALUE);

        assertThat(result)
                .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of(length, lengthy)));
    }

    @Test
    @DisplayName("an outer scope is checked when attached and open ancestors are checked when reached")
    void checksOuterScopeLifecycle() {
        final Scope<ScopeFixtures.Sym> openRoot = Scope.root();
        final Scope<ScopeFixtures.Sym> frozenChild = openRoot.child().freeze();
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.over(frozenChild);

        assertAll(
                () -> assertThatThrownBy(() -> LexicalEnv.over(openRoot))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("outer scope is not frozen"),
                () -> assertThatThrownBy(() -> environment.resolve(Name.of("missing"), VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("scope at depth 0 is not frozen; freeze it before resolving"));
    }

    @Test
    @DisplayName("with validates symbol accessors and public factories reject null")
    @SuppressWarnings({"DataFlowIssue", "NullArgumentForNonNullParameter"})
    void validatesInputs() {
        final LexicalEnv<Symbol> environment = LexicalEnv.empty();
        final Symbol missingName = new BrokenSymbol(true);
        final Symbol missingNamespace = new BrokenSymbol(false);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> LexicalEnv.empty(null))
                        .withMessage("hygiene"),
                () -> assertThatNullPointerException().isThrownBy(() -> LexicalEnv.over(null))
                        .withMessage("outer"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.with(null))
                        .withMessage("symbol"),
                () -> assertThatThrownBy(() -> environment.with(missingName))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(BrokenSymbol.class.getName())
                        .hasMessageContaining("returned null from name()"),
                () -> assertThatThrownBy(() -> environment.with(missingNamespace))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(BrokenSymbol.class.getName())
                        .hasMessageContaining("returned null from namespace()"));
    }

    @Test
    @DisplayName("resolve and visible reject null lookup arguments")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNullLookupArguments() {
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.empty();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> environment.resolve(null, VALUE))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.resolve(Name.of("x"), null))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.resolve(null, VALUE, 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.resolve(Name.of("x"), null, 0))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.visible(null))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> environment.visible(null, 0))
                        .withMessage("namespace"));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a very deep environment resolves and lists iteratively on a small stack")
    void traversesDeepEnvironmentIteratively() throws Throwable {
        final int bindingCount = 100_000;
        final ScopeFixtures.Sym outermost = symbol("v0", VALUE, "0");
        LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.<ScopeFixtures.Sym>empty().with(outermost);
        for (int index = 1; index < bindingCount; index++) {
            environment = environment.with(symbol("v" + index, VALUE, Integer.toString(index)));
        }
        final LexicalEnv<ScopeFixtures.Sym> target = environment;
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                assertThat(target.resolve(Name.of("v0"), VALUE))
                        .isEqualTo(new Resolution.Found<>(outermost));
                final List<ScopeFixtures.Sym> visible = target.visible(VALUE);
                assertAll(
                        () -> assertThat(visible).hasSize(bindingCount),
                        () -> assertThat(visible.getFirst().tag()).isEqualTo("99999"),
                        () -> assertThat(visible.getLast()).isEqualTo(outermost),
                        () -> assertThat(target.toString()).hasSizeLessThanOrEqualTo(200));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "lexical-env-small-stack", 256 * 1024);

        thread.start();
        thread.join(60_000);

        assertThat(thread.isAlive()).as("small-stack environment traversal finished").isFalse();
        if (failure.get() != null) {
            throw failure.get();
        }
    }

    @Test
    @DisplayName("the innermost name abbreviation does not split a surrogate pair")
    void abbreviatesWithoutSplittingSurrogatePair() {
        final String longName = "a".repeat(63) + "😀" + "tail";
        final LexicalEnv<ScopeFixtures.Sym> environment = LexicalEnv.<ScopeFixtures.Sym>empty()
                .with(symbol(longName, TYPE, "long"));

        assertThat(environment.toString())
                .isEqualTo("LexicalEnv[depth=1, innermost=" + "a".repeat(63) + "..., outer=none]");
    }

    /**
     * Symbol fixture returning one deliberately invalid lookup coordinate.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BrokenSymbol implements Symbol {

        /**
         * Whether the name rather than namespace is invalid.
         */
        private final boolean missingName;

        /**
         * Selects the invalid accessor.
         *
         * @param missingName whether {@link #name()} returns {@code null}
         */
        private BrokenSymbol(final boolean missingName) {
            this.missingName = missingName;
        }

        /**
         * Returns a name unless configured as invalid.
         *
         * @return the fixture name or {@code null}
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public Name name() {
            return this.missingName ? null : Name.of("x");
        }

        /**
         * Returns a namespace unless configured as invalid.
         *
         * @return the value namespace or {@code null}
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public Namespace namespace() {
            return this.missingName ? VALUE : null;
        }
    }
}
