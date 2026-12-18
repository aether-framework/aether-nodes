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

package de.splatgames.aether.nodes.wasm.decode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable decoder resource-limit values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeLimitsTest {

    @Test
    @DisplayName("defaults expose the literal decoder resource limits")
    void defaults() {
        final DecodeLimits limits = DecodeLimits.defaults();

        assertAll(
                () -> assertThat(limits.maxModuleBytes()).isEqualTo(1_073_741_824L),
                () -> assertThat(limits.maxControlDepth()).isEqualTo(65_536),
                () -> assertThat(limits.maxFunctionLocals()).isEqualTo(1_000_000L),
                () -> assertThat(limits.maxNameSectionBytes()).isEqualTo(16_777_216),
                () -> assertThat(limits.toString()).isEqualTo(
                        "DecodeLimits[moduleBytes=1073741824, controlDepth=65536, "
                                + "functionLocals=1000000, nameSectionBytes=16777216]"));
    }

    @Test
    @DisplayName("with methods accept both range ends without mutating the original")
    void acceptsRangeEndsImmutably() {
        final DecodeLimits defaults = DecodeLimits.defaults();
        final DecodeLimits minimums = defaults.withMaxModuleBytes(0)
                .withMaxControlDepth(1)
                .withMaxFunctionLocals(0)
                .withMaxNameSectionBytes(0);
        final DecodeLimits maximums = defaults.withMaxModuleBytes(Long.MAX_VALUE)
                .withMaxControlDepth(1_000_000)
                .withMaxFunctionLocals(4_294_967_295L)
                .withMaxNameSectionBytes(Integer.MAX_VALUE);

        assertAll(
                () -> assertThat(minimums.maxModuleBytes()).isZero(),
                () -> assertThat(minimums.maxControlDepth()).isOne(),
                () -> assertThat(minimums.maxFunctionLocals()).isZero(),
                () -> assertThat(minimums.maxNameSectionBytes()).isZero(),
                () -> assertThat(maximums.maxModuleBytes()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(maximums.maxControlDepth()).isEqualTo(1_000_000),
                () -> assertThat(maximums.maxFunctionLocals()).isEqualTo(4_294_967_295L),
                () -> assertThat(maximums.maxNameSectionBytes()).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(defaults).isSameAs(DecodeLimits.defaults()),
                () -> assertThat(defaults.maxControlDepth()).isEqualTo(65_536));
    }

    @Test
    @DisplayName("with methods reject every value outside their documented ranges")
    void rejectsOutOfRangeValues() {
        final DecodeLimits limits = DecodeLimits.defaults();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> limits.withMaxModuleBytes(-1))
                        .withMessageContaining("between 0 and " + Long.MAX_VALUE + ": -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> limits.withMaxControlDepth(0))
                        .withMessageContaining("between 1 and 1000000: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> limits.withMaxControlDepth(1_000_001))
                        .withMessageContaining("between 1 and 1000000: 1000001"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> limits.withMaxFunctionLocals(-1))
                        .withMessageContaining("between 0 and 4294967295: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> limits.withMaxFunctionLocals(4_294_967_296L))
                        .withMessageContaining("between 0 and 4294967295: 4294967296"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> limits.withMaxNameSectionBytes(-1))
                        .withMessageContaining("between 0 and " + Integer.MAX_VALUE + ": -1"));
    }

    @Test
    @DisplayName("equality and hashing include all four limits")
    void equalityAndHashSpread() {
        final DecodeLimits first = DecodeLimits.defaults();
        final DecodeLimits equal = DecodeLimits.defaults()
                .withMaxModuleBytes(1_073_741_824L);
        final DecodeLimits module = first.withMaxModuleBytes(first.maxModuleBytes() - 1);
        final DecodeLimits depth = first.withMaxControlDepth(first.maxControlDepth() - 1);
        final DecodeLimits locals = first.withMaxFunctionLocals(first.maxFunctionLocals() - 1);
        final DecodeLimits names = first.withMaxNameSectionBytes(first.maxNameSectionBytes() - 1);

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(module),
                () -> assertThat(first).isNotEqualTo(depth),
                () -> assertThat(first).isNotEqualTo(locals),
                () -> assertThat(first).isNotEqualTo(names),
                () -> assertThat(module.hashCode()).isNotEqualTo(depth.hashCode()),
                () -> assertThat(depth.hashCode()).isNotEqualTo(locals.hashCode()),
                () -> assertThat(locals.hashCode()).isNotEqualTo(names.hashCode()),
                () -> assertThat(first).isNotEqualTo("limits"));
    }
}
