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

package de.splatgames.aether.nodes.runtime.internal;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies guarded management availability and cumulative thread-allocation meters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeapProbeTest {

    @ParameterizedTest(name = "module={0}, supported={1}, enabled={2}, virtual={3}")
    @CsvSource(value = {
        "false, false, false, false, the jdk.management module is not available",
        "false, false, false, true,  the jdk.management module is not available",
        "false, false, true,  false, the jdk.management module is not available",
        "false, false, true,  true,  the jdk.management module is not available",
        "false, true,  false, false, the jdk.management module is not available",
        "false, true,  false, true,  the jdk.management module is not available",
        "false, true,  true,  false, the jdk.management module is not available",
        "false, true,  true,  true,  the jdk.management module is not available",
        "true,  false, false, false, thread allocation measurement is not supported",
        "true,  false, false, true,  thread allocation measurement is not supported",
        "true,  false, true,  false, thread allocation measurement is not supported",
        "true,  false, true,  true,  thread allocation measurement is not supported",
        "true,  true,  false, false, thread allocation measurement is disabled",
        "true,  true,  false, true,  thread allocation measurement is disabled",
        "true,  true,  true,  false, null",
        "true,  true,  true,  true,  the evaluating thread is virtual"
    }, nullValues = "null")
    @DisplayName("availability reasons follow their documented precedence for every input combination")
    void reasonUsesFirstUnavailableCondition(final boolean modulePresent,
            final boolean supported,
            final boolean enabled,
            final boolean virtualThread,
            @Nullable final String expected) {
        assertThat(HeapProbe.reason(modulePresent, supported, enabled, virtualThread)).isEqualTo(expected);
    }

    @Test
    @DisplayName("a virtual thread has the literal virtual-thread reason and cannot create a meter")
    void virtualThreadIsUnavailable() throws InterruptedException {
        final AtomicReference<String> reason = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofVirtual().unstarted(() -> {
            reason.set(HeapProbe.unavailableReason(Thread.currentThread()));
            try {
                HeapProbe.meter(Thread.currentThread());
            } catch (final Throwable caught) {
                failure.set(caught);
            }
        });

        thread.start();
        thread.join(60_000L);

        assertThat(thread.isAlive()).as("virtual probe thread ended within two seconds").isFalse();
        assertThat(reason.get()).isEqualTo("the evaluating thread is virtual");
        assertThat(failure.get())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("heap allocation measurement is unavailable: the evaluating thread is virtual");
    }

    @Test
    @DisplayName("a platform-thread meter grows by at least the retained array allocation")
    void platformMeterMeasuresRetainedAllocation() {
        assumeTrue(HeapProbe.unavailableReasonForPlatformThread() == null,
                "thread allocation measurement is unavailable on this JVM");
        final LongSupplier meter = HeapProbe.meter(Thread.currentThread());
        final long before = meter.getAsLong();

        final byte[] retained = new byte[1_000_000];
        retained[0] = 1;
        retained[retained.length - 1] = 2;
        final long after = meter.getAsLong();

        assertThat(after - before).isGreaterThanOrEqualTo(1_000_000L);
        assertThat(retained).contains(1, 2);
    }

    @Test
    @DisplayName("heap probe methods reject null threads")
    void rejectsNullThreads() {
        assertThatNullPointerException()
                .isThrownBy(() -> HeapProbe.unavailableReason(null))
                .withMessage("thread");
        assertThatNullPointerException()
                .isThrownBy(() -> HeapProbe.meter(null))
                .withMessage("thread");
    }
}
