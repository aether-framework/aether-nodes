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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Provides guarded access to cumulative per-platform-thread allocation measurement.
 *
 * <p>The optional management classes are resolved only after the boot layer confirms that {@code jdk.management} is
 * present. Availability is cached without enabling JVM-global measurement. Virtual threads are rejected because their
 * allocated-byte counters are unavailable on the supported JDK.
 *
 * <h2>Thread safety</h2>
 * Cached availability is immutable after class initialization, and returned meters are safe to invoke from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.ExecutionLimits#heapGuardBytes()
 */
@ApiStatus.Internal
public final class HeapProbe {

    /**
     * Prevents construction of the guarded static probe.
     */
    private HeapProbe() {
    }

    /**
     * Returns why cumulative allocation cannot be measured for a thread.
     *
     * @param thread the thread whose cumulative allocation would be measured
     * @return {@code null} when measurement is available, otherwise stable human-readable reason text
     * @throws NullPointerException if {@code thread} is {@code null}
     */
    @Nullable
    public static String unavailableReason(@NotNull final Thread thread) {
        Objects.requireNonNull(thread, "thread");
        if (Availability.PLATFORM_REASON != null) {
            return Availability.PLATFORM_REASON;
        }
        return reason(true, true, true, thread.isVirtual());
    }

    /**
     * Returns why allocation cannot be measured for a pool evaluation thread before that thread exists.
     *
     * @return {@code null} when platform-thread measurement is available, otherwise stable reason text
     */
    @Nullable
    public static String unavailableReasonForPlatformThread() {
        return Availability.PLATFORM_REASON;
    }

    /**
     * Creates a cumulative allocated-byte meter for a measurable thread.
     *
     * <p>The meter identifies the thread by its stable id. It returns {@code -1} after the target thread terminates or
     * when the VM cannot produce a value at invocation time.
     *
     * @param thread the platform thread whose cumulative allocation is measured
     * @return a supplier of cumulative allocated bytes
     * @throws NullPointerException if {@code thread} is {@code null}
     * @throws IllegalStateException if allocation measurement is unavailable for {@code thread}
     */
    @NotNull
    public static LongSupplier meter(@NotNull final Thread thread) {
        Objects.requireNonNull(thread, "thread");
        final String unavailable = unavailableReason(thread);
        if (unavailable != null) {
            throw new IllegalStateException("heap allocation measurement is unavailable: " + unavailable);
        }
        return Holder.meter(thread.threadId());
    }

    /**
     * Selects the first reason in availability-check order.
     *
     * @param modulePresent whether the optional management module is present
     * @param supported whether thread-allocation measurement is supported
     * @param enabled whether thread-allocation measurement is enabled
     * @param virtualThread whether the target is a virtual thread
     * @return the first matching reason, or {@code null} when measurement is available
     */
    @Nullable
    @Contract(pure = true)
    static String reason(final boolean modulePresent,
            final boolean supported,
            final boolean enabled,
            final boolean virtualThread) {
        if (!modulePresent) {
            return "the jdk.management module is not available";
        }
        if (!supported) {
            return "thread allocation measurement is not supported";
        }
        if (!enabled) {
            return "thread allocation measurement is disabled";
        }
        if (virtualThread) {
            return "the evaluating thread is virtual";
        }
        return null;
    }

    /**
     * Caches guarded management availability without exposing optional management types to outer method bytecode.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see HeapProbe
     */
    private static final class Availability {

        /**
         * Cached platform-thread availability reason, or {@code null} when the probe is usable.
         */
        @Nullable
        private static final String PLATFORM_REASON = platformReason();

        /**
         * Prevents construction of the availability holder.
         */
        private Availability() {
        }

        /**
         * Computes availability once, treating linkage failure as an absent optional module.
         *
         * @return the platform-thread reason or {@code null}
         */
        @Nullable
        private static String platformReason() {
            final boolean modulePresent = ModuleLayer.boot().findModule("jdk.management").isPresent();
            if (!modulePresent) {
                return reason(false, false, false, false);
            }
            try {
                return reason(true, Holder.supported(), Holder.enabled(), false);
            } catch (final LinkageError ignored) {
                return reason(false, false, false, false);
            }
        }
    }

    /**
     * Isolates every bytecode reference to management APIs behind the class-presence guard.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Availability
     */
    private static final class Holder {

        /**
         * Supported extended management bean, or {@code null} on an incompatible VM.
         */
        @Nullable
        private static final com.sun.management.ThreadMXBean BEAN = platformBean();

        /**
         * Prevents construction of the management holder.
         */
        private Holder() {
        }

        /**
         * Resolves the extended bean without changing its global enabled state.
         *
         * @return the extended bean, or {@code null} when the platform bean lacks the extension
         */
        @Nullable
        private static com.sun.management.ThreadMXBean platformBean() {
            final java.lang.management.ThreadMXBean bean = java.lang.management.ManagementFactory.getThreadMXBean();
            if (bean instanceof final com.sun.management.ThreadMXBean extended) {
                return extended;
            }
            return null;
        }

        /**
         * Reports support for cumulative thread-allocation measurement.
         *
         * @return {@code true} when the extended bean supports the operation
         */
        private static boolean supported() {
            return BEAN != null && BEAN.isThreadAllocatedMemorySupported();
        }

        /**
         * Reports whether cumulative thread-allocation measurement is enabled.
         *
         * @return {@code true} when the extended bean can currently measure allocations
         */
        private static boolean enabled() {
            return BEAN != null && BEAN.isThreadAllocatedMemoryEnabled();
        }

        /**
         * Creates the management lambda inside the guarded holder.
         *
         * @param threadId stable id of the target thread
         * @return a cumulative allocated-byte supplier
         * @throws IllegalStateException if the holder is reached without a usable bean
         */
        @NotNull
        private static LongSupplier meter(final long threadId) {
            if (BEAN == null) {
                throw new IllegalStateException("thread allocation measurement is not supported");
            }
            return () -> BEAN.getThreadAllocatedBytes(threadId);
        }
    }
}
