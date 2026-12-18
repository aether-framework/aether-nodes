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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies direct and enum registration, validation, capacity and lookup contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindRegistryTest {

    @Test
    @DisplayName("direct registration assigns dense ids and supports exact snapshots and lookup")
    void registersDirectKinds() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind first = registry.register("calc", "NUMBER", KindSpec.token());
        final SyntaxKind second = registry.register("calc.plugin", "POWER", KindSpec.fixed("**"));
        final List<SyntaxKind> snapshot = registry.kinds();

        assertAll(
                () -> assertThat(first.id()).isZero(),
                () -> assertThat(second.id()).isEqualTo(1),
                () -> assertThat(registry.size()).isEqualTo(2),
                () -> assertThat(registry.kind(0)).isSameAs(first),
                () -> assertThat(registry.kind(1)).isSameAs(second),
                () -> assertThat(registry.find("calc", "NUMBER")).isSameAs(first),
                () -> assertThat(registry.find("calc.plugin", "POWER")).isSameAs(second),
                () -> assertThat(snapshot).containsExactly(first, second),
                () -> assertThatThrownBy(() -> snapshot.add(first))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(registry).hasToString("KindRegistry[size=2]"));
    }

    @Test
    @DisplayName("snapshots do not grow after later registration")
    void keepsSnapshotsIndependentOfLaterKinds() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind first = registry.register("x", "A", KindSpec.token());
        final List<SyntaxKind> snapshot = registry.kinds();
        registry.register("x", "B", KindSpec.node());

        assertAll(
                () -> assertThat(snapshot).containsExactly(first),
                () -> assertThat(registry.kinds()).extracting(SyntaxKind::name).containsExactly("A", "B"));
    }

    @Test
    @DisplayName("namespace validation accepts exact boundaries and rejects invalid ASCII forms")
    void validatesNamespaceGrammar() {
        final String length64 = "a".repeat(64);
        final String length65 = "a".repeat(65);
        final KindRegistry registry = KindRegistry.create();

        assertAll(
                () -> assertThat(registry.register("a", "A", KindSpec.token()).namespace()).isEqualTo("a"),
                () -> assertThat(registry.register(length64, "B", KindSpec.token()).namespace())
                        .isEqualTo(length64),
                () -> assertThat(registry.register("calc.v2_x-y", "C", KindSpec.token()).namespace())
                        .isEqualTo("calc.v2_x-y"),
                () -> assertInvalidNamespace(KindRegistry.create(), ""),
                () -> assertInvalidNamespace(KindRegistry.create(), length65),
                () -> assertInvalidNamespace(KindRegistry.create(), "Calc"),
                () -> assertInvalidNamespace(KindRegistry.create(), "1calc"),
                () -> assertInvalidNamespace(KindRegistry.create(), "calc:"));
    }

    @Test
    @DisplayName("name validation accepts exact boundaries and rejects invalid ASCII forms")
    void validatesNameGrammar() {
        final String length128 = "A".repeat(128);
        final String length129 = "A".repeat(129);
        final KindRegistry registry = KindRegistry.create();

        assertAll(
                () -> assertThat(registry.register("x", "_", KindSpec.token()).name()).isEqualTo("_"),
                () -> assertThat(registry.register("x", length128, KindSpec.token()).name())
                        .isEqualTo(length128),
                () -> assertInvalidName(KindRegistry.create(), ""),
                () -> assertInvalidName(KindRegistry.create(), length129),
                () -> assertInvalidName(KindRegistry.create(), "1X"),
                () -> assertInvalidName(KindRegistry.create(), "A-B"),
                () -> assertInvalidName(KindRegistry.create(), "Größe"));
    }

    @Test
    @DisplayName("duplicate direct names are rejected before any new id is assigned")
    void rejectsDuplicateDirectName() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind existing = registry.register("x", "A", KindSpec.token());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.register("x", "A", KindSpec.node()))
                .withMessage("kind x:A is already registered");
        assertAll(
                () -> assertThat(registry.size()).isEqualTo(1),
                () -> assertThat(registry.kind(0)).isSameAs(existing));
    }

    @Test
    @DisplayName("find treats invalid syntax and case differences as ordinary misses")
    void findsOnlyExactQualifiedNames() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind plus = registry.register("calc", "PLUS", KindSpec.fixed("+"));

        assertAll(
                () -> assertThat(registry.find("calc", "PLUS")).isSameAs(plus),
                () -> assertThat(registry.find("CALC", "PLUS")).isNull(),
                () -> assertThat(registry.find("calc:", "PLUS")).isNull(),
                () -> assertThat(registry.find("", "PLUS")).isNull(),
                () -> assertThat(registry.find("calc", "plus")).isNull(),
                () -> assertThat(registry.find("calc", "")).isNull());
    }

    @Test
    @DisplayName("kind rejects negative ids and the current size with JDK index messages")
    void validatesKindIndex() {
        final KindRegistry registry = KindRegistry.create();
        fill(registry, "K", 26);

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> registry.kind(-1))
                        .withMessage("Index -1 out of bounds for length 26"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> registry.kind(26))
                        .withMessage("Index 26 out of bounds for length 26"));
    }

    @Test
    @DisplayName("identical registration sequences produce identical ids and qualified names")
    void registrationIsDeterministicAcrossRegistries() {
        final KindRegistry first = KindRegistry.create();
        final KindRegistry second = KindRegistry.create();
        first.register("x", "A", KindSpec.token());
        first.register("x", "B", KindSpec.fixed("+"));
        second.register("x", "A", KindSpec.token());
        second.register("x", "B", KindSpec.fixed("+"));

        assertAll(
                () -> assertThat(first.kinds()).extracting(SyntaxKind::id).containsExactly(0, 1),
                () -> assertThat(second.kinds()).extracting(SyntaxKind::id).containsExactly(0, 1),
                () -> assertThat(first.kinds()).extracting(SyntaxKind::qualifiedName)
                        .containsExactly("x:A", "x:B"),
                () -> assertThat(second.kinds()).extracting(SyntaxKind::qualifiedName)
                        .containsExactly("x:A", "x:B"),
                () -> assertThat(first.kind(0)).isNotSameAs(second.kind(0)));
    }

    @Test
    @DisplayName("enum registration is ordinal, atomic and discoverable through one binding")
    void registersEnumAtomically() {
        final KindRegistry registry = KindRegistry.create();
        final EnumKinds<FiveKind> binding = registry.register("five", FiveKind.class);

        assertAll(
                () -> assertThat(registry.size()).isEqualTo(5),
                () -> assertThat(binding.kinds()).extracting(SyntaxKind::id).containsExactly(0, 1, 2, 3, 4),
                () -> assertThat(binding.kinds()).extracting(SyntaxKind::name)
                        .containsExactly("A", "B", "C", "D", "E"),
                () -> assertThat(registry.binding(FiveKind.class)).isSameAs(binding),
                () -> assertThat(registry.register("five", FiveKind.class)).isSameAs(binding));
    }

    @Test
    @DisplayName("an enum class cannot be rebound to another namespace in one registry")
    void rejectsDifferentNamespaceForRegisteredEnum() {
        final KindRegistry registry = KindRegistry.create();
        registry.register("first", FiveKind.class);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.register("second", FiveKind.class))
                .withMessage("enum " + FiveKind.class.getName()
                        + " is already registered in namespace first, not second");
    }

    @Test
    @DisplayName("enum name collisions leave size and binding unchanged")
    void rejectsEnumCollisionWithoutPartialRegistration() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind existing = registry.register("five", "E", KindSpec.node());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.register("five", FiveKind.class))
                .withMessage("kind five:E is already registered");
        assertAll(
                () -> assertThat(registry.size()).isEqualTo(1),
                () -> assertThat(registry.kind(0)).isSameAs(existing),
                () -> assertThat(registry.binding(FiveKind.class)).isNull(),
                () -> assertThat(registry.find("five", "A")).isNull());
    }

    @Test
    @DisplayName("null enum specifications and declaration exceptions leave the registry unchanged")
    void rejectsInvalidSpecificationsWithoutPartialRegistration() {
        final KindRegistry registry = KindRegistry.create();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("nullspec", NullSpecKind.class))
                        .withMessage("spec() of " + NullSpecKind.class.getName() + ".ONLY returned null"),
                () -> assertThatThrownBy(() -> registry.register("throwspec", ThrowingSpecKind.class))
                        .isSameAs(ThrowingSpecKind.FAILURE),
                () -> assertThat(registry.size()).isZero(),
                () -> assertThat(registry.binding(NullSpecKind.class)).isNull(),
                () -> assertThat(registry.binding(ThrowingSpecKind.class)).isNull());
    }

    @Test
    @DisplayName("empty and invalid-name enums are rejected without registration")
    void rejectsEmptyAndInvalidNameEnums() {
        final KindRegistry registry = KindRegistry.create();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("empty", EmptyKind.class))
                        .withMessage("enum " + EmptyKind.class.getName() + " declares no constants"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("invalid", InvalidNameKind.class))
                        .withMessage("invalid kind name \"Größe\" in namespace invalid: "
                                + "expected [A-Za-z_][A-Za-z0-9_]{0,127}"),
                () -> assertThat(registry.size()).isZero());
    }

    @Test
    @DisplayName("raw non-enum and constant-body classes are rejected as non-enum declarations")
    @SuppressWarnings({"rawtypes", "unchecked", "GetClassOnEnum"})
    void rejectsRawNonEnumClasses() {
        final KindRegistry registry = KindRegistry.create();
        final Class bodyClass = CalcKind.ERROR.getClass();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("x", (Class) String.class))
                        .withMessage("not an enum class: java.lang.String"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("x", bodyClass))
                        .withMessage("not an enum class: " + bodyClass.getName()),
                () -> assertThat(registry.size()).isZero());
    }

    @Test
    @DisplayName("direct registration supports all 65535 ids and rejects the next request")
    void enforcesDirectCapacityAndDuplicatePrecedence() {
        final KindRegistry registry = KindRegistry.create();
        fill(registry, "K", KindRegistry.MAX_KINDS);

        assertAll(
                () -> assertThat(registry.size()).isEqualTo(65_535),
                () -> assertThat(registry.kind(65_534).name()).isEqualTo("K65534"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> registry.register("full", "K0", KindSpec.token()))
                        .withMessage("kind full:K0 is already registered"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> registry.register("full", "OVER", KindSpec.token()))
                        .withMessage("kind registry is full: requested 1, remaining 0 of 65535"));
    }

    @Test
    @DisplayName("an enum that does not fit leaves every remaining id unused")
    void enforcesGroupedCapacityAtomically() {
        final KindRegistry registry = KindRegistry.create();
        fill(registry, "K", 65_530);

        assertThatIllegalStateException()
                .isThrownBy(() -> registry.register("ten", TenKind.class))
                .withMessage("kind registry is full: requested 10, remaining 5 of 65535");
        assertAll(
                () -> assertThat(registry.size()).isEqualTo(65_530),
                () -> assertThat(registry.binding(TenKind.class)).isNull(),
                () -> assertThat(registry.find("ten", "A0")).isNull());
    }

    @Test
    @Timeout(60)
    @DisplayName("declaration callbacks run before the registry writer lock is acquired")
    void invokesSpecificationsOutsideWriterLock() {
        final KindRegistry registry = KindRegistry.create();
        ReentrantKind.registry = registry;

        final EnumKinds<ReentrantKind> binding = registry.register("reentrant", ReentrantKind.class);

        assertAll(
                () -> assertThat(registry.find("other", "X").id()).isZero(),
                () -> assertThat(binding.kind(ReentrantKind.FIRST).id()).isEqualTo(1),
                () -> assertThat(binding.kind(ReentrantKind.SECOND).id()).isEqualTo(2),
                () -> assertThat(registry.size()).isEqualTo(3));
    }

    @Test
    @DisplayName("enum constants receive ids after kinds already registered directly")
    void appendsEnumAfterDirectKinds() {
        final KindRegistry registry = KindRegistry.create();
        registry.register("plugin", "FIRST", KindSpec.token());
        final EnumKinds<FiveKind> binding = registry.register("five", FiveKind.class);

        assertThat(binding.kinds()).extracting(SyntaxKind::id).containsExactly(1, 2, 3, 4, 5);
    }

    @Test
    @DisplayName("binding returns null before registration and the one binding afterwards")
    void findsOptionalBinding() {
        final KindRegistry registry = KindRegistry.create();
        assertThat(registry.binding(FiveKind.class)).isNull();

        final EnumKinds<FiveKind> binding = registry.register("five", FiveKind.class);
        assertThat(registry.binding(FiveKind.class)).isSameAs(binding);
    }

    @Test
    @DisplayName("all public reference parameters reject null with their parameter name")
    @SuppressWarnings("unchecked")
    void rejectsNullParameters() {
        final KindRegistry registry = KindRegistry.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.register(null, "A", KindSpec.token()))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.register("x", null, KindSpec.token()))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.register("x", "A", null))
                        .withMessage("spec"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.register(null, CalcKind.class))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.register("x", (Class<CalcKind>) null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.find(null, "A"))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.find("x", null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> registry.binding(null))
                        .withMessage("type"));
    }

    /**
     * Registers a deterministic sequence of ordinary token kinds.
     *
     * @param registry the registry to fill
     * @param prefix the kind-name prefix
     * @param count the number of kinds to register
     */
    private static void fill(@NotNull final KindRegistry registry, @NotNull final String prefix, final int count) {
        for (int index = 0; index < count; index++) {
            registry.register("full", prefix + index, KindSpec.token());
        }
    }

    /**
     * Asserts the exact stable namespace-validation failure.
     *
     * @param registry an empty registry
     * @param namespace the invalid namespace
     */
    private static void assertInvalidNamespace(@NotNull final KindRegistry registry,
                                               @NotNull final String namespace) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.register(namespace, "A", KindSpec.token()))
                .withMessage("invalid kind namespace \"" + namespace
                        + "\": expected [a-z][a-z0-9._-]{0,63}");
    }

    /**
     * Asserts the exact stable name-validation failure.
     *
     * @param registry an empty registry
     * @param name the invalid name
     */
    private static void assertInvalidName(@NotNull final KindRegistry registry, @NotNull final String name) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> registry.register("x", name, KindSpec.token()))
                .withMessage("invalid kind name \"" + name
                        + "\" in namespace x: expected [A-Za-z_][A-Za-z0-9_]{0,127}");
    }

    /**
     * Declares five constants for grouped registration and collision tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum FiveKind implements KindDeclaration {
        /**
         * First fixture constant.
         */
        A,
        /**
         * Second fixture constant.
         */
        B,
        /**
         * Third fixture constant.
         */
        C,
        /**
         * Fourth fixture constant.
         */
        D,
        /**
         * Fifth fixture constant.
         */
        E;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Declares ten constants for grouped capacity validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum TenKind implements KindDeclaration {
        /**
         * Constant zero.
         */
        A0,
        /**
         * Constant one.
         */
        A1,
        /**
         * Constant two.
         */
        A2,
        /**
         * Constant three.
         */
        A3,
        /**
         * Constant four.
         */
        A4,
        /**
         * Constant five.
         */
        A5,
        /**
         * Constant six.
         */
        A6,
        /**
         * Constant seven.
         */
        A7,
        /**
         * Constant eight.
         */
        A8,
        /**
         * Constant nine.
         */
        A9;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Declares no constants to exercise empty-enum validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EmptyKind implements KindDeclaration {
        ;

        /**
         * Returns an ordinary token specification if a constant could exist.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Declares a Unicode identifier that the ASCII kind-name grammar rejects.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("UnicodeInCode")
    private enum InvalidNameKind implements KindDeclaration {
        /**
         * Invalid non-ASCII declaration name.
         */
        Größe;

        /**
         * Returns an ordinary token specification.
         *
         * @return a token specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return KindSpec.token();
        }
    }

    /**
     * Returns {@code null} to exercise declaration validation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum NullSpecKind implements KindDeclaration {
        /**
         * Sole fixture constant.
         */
        ONLY;

        /**
         * Returns the deliberately invalid null specification.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public KindSpec spec() {
            return null;
        }
    }

    /**
     * Throws a stable exception to verify callback propagation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ThrowingSpecKind implements KindDeclaration {
        /**
         * Sole fixture constant.
         */
        ONLY;

        /**
         * Stores the exact callback exception expected by the test.
         */
        @SuppressWarnings("StaticAssignmentOfThrowable")
        private static final IllegalStateException FAILURE = new IllegalStateException("declaration failed");

        /**
         * Throws the fixture failure instead of returning a specification.
         *
         * @return no value because the method always throws
         * @throws IllegalStateException always, using {@link #FAILURE}
         */
        @NotNull
        @Override
        public KindSpec spec() {
            throw FAILURE;
        }
    }

    /**
     * Registers another kind from a second thread while its specification is requested.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ReentrantKind implements KindDeclaration {
        /**
         * Starts the cross-thread registration.
         */
        FIRST,
        /**
         * Returns normally after the first declaration callback.
         */
        SECOND;

        /**
         * Supplies the registry used by the cross-thread callback fixture.
         */
        private static KindRegistry registry;

        /**
         * Registers another kind from a separate thread for the first constant.
         *
         * @return an ordinary token specification
         * @throws AssertionError if the registration thread is interrupted or fails
         */
        @NotNull
        @Override
        public KindSpec spec() {
            if (this == FIRST) {
                final Throwable[] failure = new Throwable[1];
                final Thread thread = Thread.ofPlatform().name("kind-registry-reentrant").start(() -> {
                    try {
                        registry.register("other", "X", KindSpec.token());
                    } catch (final Throwable exception) {
                        failure[0] = exception;
                    }
                });
                try {
                    thread.join();
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("interrupted while waiting for registration", exception);
                }
                if (failure[0] != null) {
                    throw new AssertionError("cross-thread registration failed", failure[0]);
                }
            }
            return KindSpec.token();
        }
    }
}
