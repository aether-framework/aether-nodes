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

package de.splatgames.aether.nodes.runtime.capability;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies capability-set validation, exact lookup, ordering and immutable copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapabilitySetTest {

    /**
     * First capability name for sorting tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Alpha extends Capability {
    }

    /**
     * Second capability name for sorting tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Beta extends Capability {
    }

    /**
     * Non-capability interface used to exercise raw generic misuse.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Plain {
    }

    /**
     * First capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface A extends Capability {
    }

    /**
     * Second capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface B extends A {
    }

    /**
     * Third capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface C extends B {
    }

    /**
     * Fourth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface D extends C {
    }

    /**
     * Fifth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface E extends D {
    }

    /**
     * Sixth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface F extends E {
    }

    /**
     * Seventh capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface G extends F {
    }

    /**
     * Eighth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface H extends G {
    }

    /**
     * Ninth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface I extends H {
    }

    /**
     * Tenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface J extends I {
    }

    /**
     * Eleventh capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface K extends J {
    }

    /**
     * Twelfth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface L extends K {
    }

    /**
     * Thirteenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface M extends L {
    }

    /**
     * Fourteenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface N extends M {
    }

    /**
     * Fifteenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface O extends N {
    }

    /**
     * Sixteenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface P extends O {
    }

    /**
     * Seventeenth capability type used to exercise bounded rendering.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Q extends P {
    }

    @Test
    @DisplayName("the empty set is shared while builder results remain independent")
    void sharesOnlyTheCanonicalEmptySet() {
        final CapabilitySet built = CapabilitySet.none().toBuilder().build();
        assertAll(
                () -> assertThat(CapabilitySet.none()).isSameAs(CapabilitySet.none()),
                () -> assertThat(CapabilitySet.none().types()).isEmpty(),
                () -> assertThat(built.types()).isEmpty(),
                () -> assertThat(built).isNotSameAs(CapabilitySet.none()));
    }

    @Test
    @DisplayName("grants use exact type identity and re-granting replaces in place")
    void grantsAndReplaces() {
        final Alpha first = new Alpha() { };
        final Alpha second = new Alpha() { };
        final CapabilitySet set = CapabilitySet.builder()
                .grant(Alpha.class, first)
                .grant(Alpha.class, second)
                .build();

        assertAll(
                () -> assertThat(set.find(Alpha.class)).isSameAs(second),
                () -> assertThat(set.require(Alpha.class)).isSameAs(second),
                () -> assertThat(set.has(Alpha.class)).isTrue(),
                () -> assertThat(set.has(Beta.class)).isFalse(),
                () -> assertThat(set.types()).containsExactly(Alpha.class));
    }

    @Test
    @DisplayName("types are sorted by binary name and revoke preserves source immutability")
    void sortsAndRevokes() {
        final Alpha alpha = new Alpha() { };
        final Beta beta = new Beta() { };
        final CapabilitySet source = CapabilitySet.builder()
                .grant(Beta.class, beta)
                .grant(Alpha.class, alpha)
                .build();
        final CapabilitySet changed = source.toBuilder().revoke(Beta.class).revoke(Beta.class).build();

        assertAll(
                () -> assertThat(source.types()).containsExactly(Alpha.class, Beta.class),
                () -> assertThat(changed.types()).containsExactly(Alpha.class),
                () -> assertThat(source.has(Beta.class)).isTrue(),
                () -> assertThat(source.toString()).isEqualTo(
                        "CapabilitySet[de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$Alpha, "
                                + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$Beta]"));
    }

    @Test
    @DisplayName("bounded rendering retains sixteen names and reports the remaining count")
    void boundsRenderedNames() {
        final Q capability = new Q() { };
        final CapabilitySet set = CapabilitySet.builder()
                .grant(A.class, capability)
                .grant(B.class, capability)
                .grant(C.class, capability)
                .grant(D.class, capability)
                .grant(E.class, capability)
                .grant(F.class, capability)
                .grant(G.class, capability)
                .grant(H.class, capability)
                .grant(I.class, capability)
                .grant(J.class, capability)
                .grant(K.class, capability)
                .grant(L.class, capability)
                .grant(M.class, capability)
                .grant(N.class, capability)
                .grant(O.class, capability)
                .grant(P.class, capability)
                .grant(Q.class, capability)
                .build();

        assertThat(set.toString()).isEqualTo(
                "CapabilitySet[de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$A, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$B, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$C, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$D, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$E, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$F, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$G, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$H, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$I, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$J, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$K, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$L, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$M, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$N, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$O, "
                        + "de.splatgames.aether.nodes.runtime.capability.CapabilitySetTest$P, ... 1 more]");
    }

    @Test
    @DisplayName("lookup and revoke reject null exact types")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullLookupTypes() {
        final CapabilitySet set = CapabilitySet.none();
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> set.find(null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> set.require(null)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> set.has(null)).withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> set.toBuilder().revoke(null))
                        .withMessage("type"));
    }

    @Test
    @DisplayName("grant rejects classes, the marker, unrelated interfaces and mismatched instances")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesGrant() {
        final Alpha alpha = new Alpha() { };
        final Beta beta = new Beta() { };
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> grantRaw(String.class, alpha))
                        .withMessageContaining("must be an interface"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> grantRaw(Capability.class, alpha))
                        .withMessage("capability type must be a sub-interface of Capability"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> grantRaw(Plain.class, alpha))
                        .withMessageContaining("must extend Capability"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> grantRaw(Alpha.class, beta))
                        .withMessageContaining("instance does not implement"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CapabilitySet.builder().grant(Alpha.class, null))
                        .withMessage("instance"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> grantRaw(null, alpha))
                        .withMessage("type"));
    }

    /**
     * Calls the generic grant method through erased types to exercise runtime validation.
     *
     * @param type the raw candidate key
     * @param instance the capability instance
     */
    @SuppressWarnings({"rawtypes", "unchecked", "CheckReturnValue", "NullableProblems"})
    private static void grantRaw(@NotNull final Class type, @NotNull final Capability instance) {
        CapabilitySet.builder().grant(type, instance);
    }
}
