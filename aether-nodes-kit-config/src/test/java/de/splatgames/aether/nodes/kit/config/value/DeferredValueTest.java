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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred computation identity, sites, deterministic rendering, and invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DeferredValueTest {

    @Test
    @DisplayName("distinct computations remain distinct while sites are ignored only by sameness")
    void comparesComputationIdentity() {
        final DeferredComputation firstComputation = context -> IntegerValue.of(1);
        final DeferredComputation secondComputation = context -> IntegerValue.of(1);
        final DeferredValue first = new DeferredValue(firstComputation, Span.of(0, 1, 2));
        final DeferredValue sameComputationOtherSite = new DeferredValue(firstComputation, Span.of(1, 1, 2));
        final DeferredValue same = new DeferredValue(firstComputation, Span.of(0, 1, 2));
        final DeferredValue second = new DeferredValue(secondComputation, Span.of(0, 1, 2));

        assertAll(
                () -> assertThat(first).isNotEqualTo(sameComputationOtherSite),
                () -> assertThat(first.sameAs(sameComputationOtherSite)).isTrue(),
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.sameAs(second)).isFalse());
    }

    @Test
    @DisplayName("factory uses a null site and rendering never exposes computation identity")
    void createsAndRendersDeferredValues() {
        final DeferredValue withoutSite = DeferredValue.of(context -> NullValue.INSTANCE);
        final DeferredValue withSite = new DeferredValue(context -> NullValue.INSTANCE, Span.of(0, 4, 9));

        assertAll(
                () -> assertThat(withoutSite.site()).isNull(),
                () -> assertThat(withoutSite).hasToString("DeferredValue[site=null]"),
                () -> assertThat(withSite).hasToString("DeferredValue[site=#0:4..9]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DeferredValue.of(null))
                        .withMessage("computation"));
    }

    @Test
    @DisplayName("stored computation receives the supplied force context")
    void invokesStoredComputation() {
        final ConfigValue expected = StringValue.of("answer");
        final DeferredValue value = DeferredValue.of(context -> context.lookup(ConfigPath.of("dependency")));

        assertThat(value.computation().compute(new FakeContext(expected))).isSameAs(expected);
    }

    /**
     * Supplies deterministic values to a deferred computation without a resolution engine.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeContext implements ForceContext {

        /**
         * Value returned by every lookup.
         */
        @NotNull
        private final ConfigValue lookupValue;

        /**
         * Definition exposed as the active deferred definition.
         */
        @NotNull
        private final Definition definition;

        /**
         * Collector exposed to the computation.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Creates a fake returning one fixed lookup value.
         *
         * @param lookupValue the value returned by lookup
         */
        private FakeContext(@NotNull final ConfigValue lookupValue) {
            this.lookupValue = lookupValue;
            this.definition = Definition.builder(ConfigPath.of("derived"), NullValue.INSTANCE).build();
            this.diagnostics = Diagnostics.create();
        }

        /**
         * Returns the fixed active path.
         *
         * @return {@code derived}
         */
        @Override
        @NotNull
        public ConfigPath path() {
            return ConfigPath.of("derived");
        }

        /**
         * Returns the fixed active definition.
         *
         * @return the fake definition
         */
        @Override
        @NotNull
        public Definition definition() {
            return this.definition;
        }

        /**
         * Returns the fake diagnostic collector.
         *
         * @return the collector
         */
        @Override
        @NotNull
        public Diagnostics diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns the configured value for every non-null path.
         *
         * @param path the ignored non-null path
         * @return the configured value
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @Override
        @NotNull
        public ConfigValue lookup(@NotNull final ConfigPath path) {
            Objects.requireNonNull(path, "path");
            return this.lookupValue;
        }

        /**
         * Returns the outermost computation depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }
    }
}
