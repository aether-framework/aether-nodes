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

package de.splatgames.aether.nodes.preprocess.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared preprocessing run setup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RunSupportTest {

    @Test
    @DisplayName("snapshot setup reuses an existing snapshot and wraps a plain resolver once")
    void preparesSnapshot() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/x", "x"));
        final ResourceSnapshot snapshot = ResourceResolvers.snapshot(resolver);

        assertAll(
                () -> assertThat(RunSupport.snapshotFor(snapshot)).isSameAs(snapshot),
                () -> assertThat(RunSupport.snapshotFor(resolver)).isNotSameAs(snapshot),
                () -> assertThat(RunSupport.snapshotFor(resolver).delegate()).isSameAs(resolver),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RunSupport.snapshotFor(null))
                        .withMessage("resolver"));
    }

    @Test
    @DisplayName("effective cancellation is unchanged without a budget and observes budget cancellation")
    void preparesCancellation() {
        final Cancellation caller = () -> false;
        final CancellationSource source = CancellationSource.create();
        final Budget budget = Budget.create(BudgetLimits.defaults(), source.token());
        final Cancellation combined = RunSupport.cancellationFor(caller, budget);
        source.cancel();

        assertAll(
                () -> assertThat(RunSupport.cancellationFor(caller, null)).isSameAs(caller),
                () -> assertThat(combined.isCancelled()).isTrue(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RunSupport.cancellationFor(null, null))
                        .withMessage("cancellation"));
    }
}
