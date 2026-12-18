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

import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.IDENTITY;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.FUNCTION;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.TYPE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.Ns.VALUE;
import static de.splatgames.aether.nodes.analysis.scope.ScopeFixtures.symbol;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scope lifecycle, declaration, lookup and ordering contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeTest {

    @Test
    @DisplayName("a root and its children expose immutable ancestry metadata")
    void createsRootAndChildren() {
        final Scope<ScopeFixtures.Sym> root = Scope.root(IDENTITY);
        final Scope<ScopeFixtures.Sym> childBeforeFreeze = root.child();
        final ScopeFixtures.Sym late = symbol("late", VALUE, "late");
        root.declare(late);
        root.freeze();
        final Scope<ScopeFixtures.Sym> childAfterFreeze = root.child();
        childBeforeFreeze.freeze();

        assertAll(
                () -> assertThat(root.parent()).isNull(),
                () -> assertThat(root.depth()).isZero(),
                () -> assertThat(root.hygiene()).isSameAs(IDENTITY),
                () -> assertThat(root.isFrozen()).isTrue(),
                () -> assertThat(childBeforeFreeze.parent()).isSameAs(root),
                () -> assertThat(childBeforeFreeze.depth()).isEqualTo(1),
                () -> assertThat(childBeforeFreeze.hygiene()).isSameAs(IDENTITY),
                () -> assertThat(childBeforeFreeze.isFrozen()).isTrue(),
                () -> assertThat(childBeforeFreeze.resolve(Name.of("late"), VALUE))
                        .isEqualTo(new Resolution.Found<>(late)),
                () -> assertThat(childAfterFreeze.parent()).isSameAs(root),
                () -> assertThat(childAfterFreeze.isFrozen()).isFalse());
    }

    @Test
    @DisplayName("accepted declarations use one ordinal sequence across namespaces")
    void declaresAcrossNamespaces() {
        final ScopeFixtures.Sym value = symbol("x", VALUE, "value");
        final ScopeFixtures.Sym type = symbol("x", TYPE, "type");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();

        final Declared<ScopeFixtures.Sym> first = scope.declare(value);
        final Declared<ScopeFixtures.Sym> second = scope.declare(type);

        assertAll(
                () -> assertThat(first).isEqualTo(new Declared.Ok<>(value, 0)),
                () -> assertThat(second).isEqualTo(new Declared.Ok<>(type, 1)),
                () -> assertThat(scope.declarations()).containsExactly(value, type));
    }

    @Test
    @DisplayName("duplicates are rejected without consuming an ordinal while overloads are retained")
    void handlesDuplicatesAndOverloads() {
        final ScopeFixtures.Sym firstValue = symbol("x", VALUE, "first");
        final ScopeFixtures.Sym duplicateValue = symbol("x", VALUE, "duplicate");
        final ScopeFixtures.Sym firstFunction = symbol("f", FUNCTION, "first function");
        final ScopeFixtures.Sym secondFunction = symbol("f", FUNCTION, "second function");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();

        final Declared<ScopeFixtures.Sym> first = scope.declare(firstValue);
        final Declared<ScopeFixtures.Sym> duplicate = scope.declare(duplicateValue);
        final Declared<ScopeFixtures.Sym> overloadOne = scope.declare(firstFunction);
        final Declared<ScopeFixtures.Sym> overloadTwo = scope.declare(secondFunction);
        scope.freeze();

        assertAll(
                () -> assertThat(first).isEqualTo(new Declared.Ok<>(firstValue, 0)),
                () -> assertThat(duplicate).isEqualTo(new Declared.Duplicate<>(duplicateValue, firstValue)),
                () -> assertThat(overloadOne).isEqualTo(new Declared.Ok<>(firstFunction, 1)),
                () -> assertThat(overloadTwo).isEqualTo(new Declared.Ok<>(secondFunction, 2)),
                () -> assertThat(scope.declarations()).containsExactly(firstValue, firstFunction, secondFunction),
                () -> assertThat(scope.resolve(Name.of("f"), FUNCTION))
                        .isEqualTo(new Resolution.Overloaded<>(List.of(firstFunction, secondFunction))));
    }

    @Test
    @DisplayName("freezing is idempotent and prevents later declarations")
    void freezesIdempotently() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(symbol("x", VALUE, "x"));

        final Scope<ScopeFixtures.Sym> first = scope.freeze();
        final Scope<ScopeFixtures.Sym> second = scope.freeze();

        assertAll(
                () -> assertThat(first).isSameAs(scope),
                () -> assertThat(second).isSameAs(scope),
                () -> assertThatThrownBy(() -> scope.declare(symbol("y", VALUE, "y")))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("scope is frozen"));
    }

    @Test
    @DisplayName("lookup checks only scopes reached before a match")
    void checksOnlyVisitedScopesForFreeze() {
        final ScopeFixtures.Sym childSymbol = symbol("child", VALUE, "child");
        final Scope<ScopeFixtures.Sym> openRoot = Scope.root();
        final Scope<ScopeFixtures.Sym> frozenChild = openRoot.child();
        frozenChild.declare(childSymbol);
        frozenChild.freeze();

        assertAll(
                () -> assertThat(frozenChild.resolve(Name.of("child"), VALUE))
                        .isEqualTo(new Resolution.Found<>(childSymbol)),
                () -> assertThatThrownBy(() -> frozenChild.resolve(Name.of("missing"), VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("scope at depth 0 is not frozen; freeze it before resolving"),
                () -> assertThatThrownBy(() -> openRoot.resolve(Name.of("missing"), VALUE))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("scope at depth 0 is not frozen; freeze it before resolving"));
    }

    @Test
    @DisplayName("local lookup ignores a parent while ordinary lookup observes child shadowing")
    void resolvesLocallyAndThroughParents() {
        final ScopeFixtures.Sym parentSymbol = symbol("x", VALUE, "parent");
        final ScopeFixtures.Sym childSymbol = symbol("x", VALUE, "child");
        final Scope<ScopeFixtures.Sym> parent = Scope.root();
        parent.declare(parentSymbol);
        parent.freeze();
        final Scope<ScopeFixtures.Sym> child = parent.child();
        child.declare(childSymbol);
        child.freeze();

        assertAll(
                () -> assertThat(child.resolve(Name.of("x"), VALUE))
                        .isEqualTo(new Resolution.Found<>(childSymbol)),
                () -> assertThat(child.resolveLocal(Name.of("x"), VALUE, 0))
                        .isEqualTo(new Resolution.Found<>(childSymbol)),
                () -> assertThat(child.resolveLocal(Name.of("parentOnly"), VALUE, 0))
                        .isEqualTo(new Resolution.NotFound<>(Name.of("parentOnly"), List.of())));
    }

    @Test
    @DisplayName("local lookup does not read an open parent or suggest its declarations")
    void resolvesLocallyWithoutVisitingParents() {
        final Scope<ScopeFixtures.Sym> openParent = Scope.root();
        openParent.declare(symbol("length", VALUE, "parent length"));
        final Scope<ScopeFixtures.Sym> child = openParent.child();
        child.declare(symbol("left", VALUE, "child left"));
        child.freeze();

        assertThat(child.resolveLocal(Name.of("lenght"), VALUE, 0))
                .isEqualTo(new Resolution.NotFound<>(Name.of("lenght"), List.of()));
    }

    @Test
    @DisplayName("resolveBefore restricts only local declaration ordinals")
    void resolvesBeforeOrdinal() {
        final ScopeFixtures.Sym parentX = symbol("x", VALUE, "parent");
        final Scope<ScopeFixtures.Sym> parent = Scope.root();
        parent.declare(parentX);
        parent.freeze();
        final Scope<ScopeFixtures.Sym> child = parent.child();
        child.declare(symbol("a", TYPE, "a"));
        child.declare(symbol("b", TYPE, "b"));
        child.declare(symbol("c", TYPE, "c"));
        final ScopeFixtures.Sym childX = symbol("x", VALUE, "child");
        child.declare(childX);
        child.freeze();

        assertAll(
                () -> assertThat(child.resolveBefore(Name.of("x"), VALUE, 0, 3))
                        .isEqualTo(new Resolution.Found<>(parentX)),
                () -> assertThat(child.resolveBefore(Name.of("x"), VALUE, 0, 4))
                        .isEqualTo(new Resolution.Found<>(childX)),
                () -> assertThat(child.resolveBefore(Name.of("x"), VALUE, 0, 100))
                        .isEqualTo(new Resolution.Found<>(childX)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> child.resolveBefore(Name.of("x"), VALUE, 0, -1))
                        .withMessage("ordinalExclusive must not be negative: -1"));
    }

    @Test
    @DisplayName("visible and shadowed declarations preserve nearest-scope and declaration order")
    void listsVisibleAndShadowedDeclarations() {
        final ScopeFixtures.Sym rootX = symbol("x", VALUE, "root x");
        final ScopeFixtures.Sym rootY = symbol("y", VALUE, "root y");
        final Scope<ScopeFixtures.Sym> root = Scope.root();
        root.declare(rootX);
        root.declare(rootY);
        root.freeze();
        final ScopeFixtures.Sym middleX = symbol("x", VALUE, "middle x");
        final Scope<ScopeFixtures.Sym> middle = root.child();
        middle.declare(middleX);
        middle.freeze();
        final ScopeFixtures.Sym childX = symbol("x", VALUE, "child x");
        final Scope<ScopeFixtures.Sym> child = middle.child();
        child.declare(childX);

        assertAll(
                () -> assertThat(child.shadowedBy(childX)).containsExactly(middleX, rootX),
                () -> assertThat(child.freeze().visible(VALUE)).containsExactly(childX, rootY));
    }

    @Test
    @DisplayName("visible declarations retain nearest overloads and distinguish hygiene contexts")
    void listsVisibleDeclarationsByContextAndOverloadSet() {
        final ScopeFixtures.Sym rootFunction = symbol("f", FUNCTION, "root function");
        final ScopeFixtures.Sym rootContextSeven = symbol("x", VALUE, 7, "root x7");
        final Scope<ScopeFixtures.Sym> root = Scope.root(IDENTITY);
        root.declare(rootFunction);
        root.declare(rootContextSeven);
        root.freeze();
        final ScopeFixtures.Sym childFunctionOne = symbol("f", FUNCTION, "child f1");
        final ScopeFixtures.Sym childFunctionTwo = symbol("f", FUNCTION, "child f2");
        final ScopeFixtures.Sym childContextZero = symbol("x", VALUE, 0, "child x0");
        final Scope<ScopeFixtures.Sym> child = root.child();
        child.declare(childFunctionOne);
        child.declare(childFunctionTwo);
        child.declare(childContextZero);
        child.freeze();

        assertAll(
                () -> assertThat(child.visible(FUNCTION)).containsExactly(childFunctionOne, childFunctionTwo),
                () -> assertThat(child.visible(VALUE)).containsExactly(childContextZero, rootContextSeven),
                () -> assertThat(child.visible(VALUE, 7)).containsExactly(rootContextSeven));
    }

    @Test
    @DisplayName("declaration snapshots are fresh while open and cached after freezing")
    void snapshotsAndCachesDeclarations() {
        final ScopeFixtures.Sym first = symbol("a", VALUE, "a");
        final ScopeFixtures.Sym second = symbol("b", VALUE, "b");
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(first);

        final List<ScopeFixtures.Sym> firstSnapshot = scope.declarations();
        final List<ScopeFixtures.Sym> secondSnapshot = scope.declarations();
        scope.declare(second);
        scope.freeze();
        final List<ScopeFixtures.Sym> firstFrozen = scope.declarations();
        final List<ScopeFixtures.Sym> secondFrozen = scope.declarations();

        assertAll(
                () -> assertThat(firstSnapshot).containsExactly(first),
                () -> assertThat(firstSnapshot).isNotSameAs(secondSnapshot),
                () -> assertThat(firstFrozen).containsExactly(first, second),
                () -> assertThat(firstFrozen).isSameAs(secondFrozen),
                () -> assertThatThrownBy(() -> firstFrozen.add(first))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("a bounded string summary omits declaration text")
    void rendersBoundedSummary() {
        final Scope<ScopeFixtures.Sym> scope = Scope.root();
        scope.declare(symbol("secret", VALUE, "large details"));
        scope.declare(symbol("other", TYPE, "other details"));
        scope.freeze();

        assertThat(scope.toString()).isEqualTo("Scope[depth=0, declarations=2, frozen]");
    }

    @Test
    @DisplayName("equal non-enum namespace instances address the same declaration")
    void comparesNamespacesByEquality() {
        final EqualNamespace declaredNamespace = new EqualNamespace("VALUE");
        final EqualNamespace lookupNamespace = new EqualNamespace("VALUE");
        final PlainSymbol symbol = new PlainSymbol(Name.of("x"), declaredNamespace);
        final Scope<PlainSymbol> scope = Scope.root();
        scope.declare(symbol);
        scope.freeze();

        assertThat(scope.resolve(Name.of("x"), lookupNamespace)).isEqualTo(new Resolution.Found<>(symbol));
    }

    @Test
    @DisplayName("public reference parameters reject null with their parameter names")
    @SuppressWarnings({"DataFlowIssue", "NullArgumentForNonNullParameter"})
    void rejectsNullArguments() {
        final Scope<ScopeFixtures.Sym> open = Scope.root();
        final Scope<ScopeFixtures.Sym> frozen = Scope.<ScopeFixtures.Sym>root().freeze();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Scope.root(null)).withMessage("hygiene"),
                () -> assertThatNullPointerException().isThrownBy(() -> open.declare(null)).withMessage("symbol"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.resolve(null, VALUE))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.resolve(Name.of("x"), null))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> frozen.resolve(Name.of("x"), VALUE, 0, null))
                        .withMessage("visibility"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.resolveLocal(null, VALUE, 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.resolveLocal(Name.of("x"), null, 0))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.resolveBefore(null, VALUE, 0, 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> frozen.resolveBefore(Name.of("x"), null, 0, 0))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.visible(null)).withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.visible(null, 0))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> frozen.shadowedBy(null))
                        .withMessage("symbol"));
    }

    @Test
    @DisplayName("symbols returning null lookup coordinates are rejected with their implementation name")
    void rejectsBrokenSymbols() {
        final Scope<Symbol> missingNameScope = Scope.root();
        final Symbol missingName = new MissingNameSymbol();
        final Scope<Symbol> missingNamespaceScope = Scope.root();
        final Symbol missingNamespace = new MissingNamespaceSymbol();
        final Scope<Symbol> frozenParent = Scope.<Symbol>root().freeze();
        final Scope<Symbol> child = frozenParent.child();

        assertAll(
                () -> assertThatThrownBy(() -> missingNameScope.declare(missingName))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(MissingNameSymbol.class.getName())
                        .hasMessageContaining("returned null from name()"),
                () -> assertThatThrownBy(() -> missingNamespaceScope.declare(missingNamespace))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(MissingNamespaceSymbol.class.getName())
                        .hasMessageContaining("returned null from namespace()"),
                () -> assertThatThrownBy(() -> child.shadowedBy(missingName))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(MissingNameSymbol.class.getName())
                        .hasMessageContaining("returned null from name()"),
                () -> assertThatThrownBy(() -> child.shadowedBy(missingNamespace))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(MissingNamespaceSymbol.class.getName())
                        .hasMessageContaining("returned null from namespace()"));
    }

    /**
     * Equality-based namespace fixture.
     *
     * @param name the stable namespace name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EqualNamespace(@NotNull String name) implements Namespace {
    }

    /**
     * Symbol carrying a custom namespace implementation.
     *
     * @param name the symbol name
     * @param namespace the custom namespace
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PlainSymbol(@NotNull Name name, @NotNull EqualNamespace namespace) implements Symbol {
    }

    /**
     * Violates the symbol contract by returning a null name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MissingNameSymbol implements Symbol {

        /**
         * Returns the deliberately invalid fixture value.
         *
         * @return {@code null}
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public Name name() {
            return null;
        }

        /**
         * Returns an otherwise valid namespace.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return VALUE;
        }
    }

    /**
     * Violates the symbol contract by returning a null namespace.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MissingNamespaceSymbol implements Symbol {

        /**
         * Returns an otherwise valid name.
         *
         * @return the fixture name
         */
        @NotNull
        @Override
        public Name name() {
            return Name.of("x");
        }

        /**
         * Returns the deliberately invalid fixture value.
         *
         * @return {@code null}
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public Namespace namespace() {
            return null;
        }
    }
}
