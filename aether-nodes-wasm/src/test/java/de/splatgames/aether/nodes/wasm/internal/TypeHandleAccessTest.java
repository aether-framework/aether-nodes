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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies decoder-owned type-handle minting through the internal access bridge.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeHandleAccessTest {

    @Test
    @DisplayName("decoder owners are negative, unique and allocated in descending order")
    void allocatesDistinctDescendingOwners() {
        WasmFeatures.wasm3();

        final long first = TypeHandleAccess.newOwner();
        final long second = TypeHandleAccess.newOwner();

        assertThat(first).isNegative();
        assertThat(second).isEqualTo(first - 1);
    }

    @Test
    @DisplayName("minted handles retain their owner, serial and bounded debug name")
    void roundTripsMintedHandleState() {
        WasmFeatures.wasm3();
        final long owner = TypeHandleAccess.newOwner();

        final TypeHandle handle = TypeHandleAccess.mint(owner, 7, "7");

        assertThat(TypeHandleAccess.owner(handle)).isEqualTo(owner);
        assertThat(TypeHandleAccess.serial(handle)).isEqualTo(7);
        assertThat(handle).hasToString("type $7");
    }

    @Test
    @DisplayName("minting rejects builder owners and null debug names")
    void rejectsInvalidMintArguments() {
        WasmFeatures.wasm3();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> TypeHandleAccess.mint(0, 0, "0"))
                .withMessage("decoded type-handle owner must be negative: 0");
        assertThatNullPointerException()
                .isThrownBy(() -> TypeHandleAccess.mint(-1, 0, null))
                .withMessage("debugName");
    }

    @Test
    @DisplayName("install keeps the first accessor")
    void installationIsFirstWins() {
        WasmFeatures.wasm3();
        TypeHandleAccess.install(new ReplacingAccessor());

        assertThat(TypeHandleAccess.newOwner()).isNegative();
    }

    @Test
    @DisplayName("bridge accessors reject null references")
    void rejectsNullReferences() {
        WasmFeatures.wasm3();

        assertThatNullPointerException()
                .isThrownBy(() -> TypeHandleAccess.install(null))
                .withMessage("accessor");
        assertThatNullPointerException()
                .isThrownBy(() -> TypeHandleAccess.owner(null))
                .withMessage("handle");
        assertThatNullPointerException()
                .isThrownBy(() -> TypeHandleAccess.serial(null))
                .withMessage("handle");
    }

    /**
     * Supplies values that make replacement visible if installation is not first-wins.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReplacingAccessor implements TypeHandleAccess.Accessor {

        /**
         * Returns a non-decoder owner sentinel.
         *
         * @return zero
         */
        @Override
        public long newOwner() {
            return 0;
        }

        /**
         * Fails because the replacement must never become active.
         *
         * @param owner ignored owner
         * @param serial ignored serial
         * @param debugName ignored debug name
         * @return no value
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public TypeHandle mint(final long owner, final int serial, @NotNull final String debugName) {
            throw new AssertionError("replacement accessor installed");
        }

        /**
         * Fails because the replacement must never become active.
         *
         * @param handle ignored handle
         * @return no value
         * @throws AssertionError always
         */
        @Override
        public long owner(@NotNull final TypeHandle handle) {
            throw new AssertionError("replacement accessor installed");
        }

        /**
         * Fails because the replacement must never become active.
         *
         * @param handle ignored handle
         * @return no value
         * @throws AssertionError always
         */
        @Override
        public int serial(@NotNull final TypeHandle handle) {
            throw new AssertionError("replacement accessor installed");
        }
    }
}
