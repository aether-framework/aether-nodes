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
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Creates named daemon platform threads with explicit native stacks for guest evaluation.
 *
 * <p>Thread names are unique across all evaluators in the JVM. Inheritable thread-local values are deliberately not
 * copied into guest evaluation. Executors start workers lazily and retire every idle worker after sixty seconds.
 *
 * <h2>Thread safety</h2>
 * Factory and executor construction are thread-safe; name allocation uses a single atomic JVM-wide sequence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.Evaluator
 */
@ApiStatus.Internal
public final class EvaluationThreads {

    /**
     * Prefix shared by every runtime evaluation worker name.
     */
    public static final String NAME_PREFIX = "aether-eval-";

    /**
     * JVM-wide worker-name sequence.
     */
    @NotNull
    private static final AtomicLong COUNTER = new AtomicLong();

    /**
     * Prevents construction of the thread utility.
     */
    private EvaluationThreads() {
    }

    /**
     * Creates a factory for daemon platform threads with the requested native stack size.
     *
     * @param stackSize positive requested stack size in bytes
     * @return an independent thread factory sharing the JVM-wide name sequence
     * @throws IllegalArgumentException if {@code stackSize} is less than one
     */
    @NotNull
    public static ThreadFactory factory(final long stackSize) {
        if (stackSize < 1L) {
            throw new IllegalArgumentException("stackSize must be positive: " + stackSize);
        }
        return runnable -> Thread.ofPlatform()
                .daemon(true)
                .name(NAME_PREFIX + COUNTER.incrementAndGet())
                .stackSize(stackSize)
                .inheritInheritableThreadLocals(false)
                .unstarted(runnable);
    }

    /**
     * Creates a fixed-size, lazily populated evaluation executor.
     *
     * <p>The queue receives at most {@code maxThreads} tasks when used by the evaluator's matching permit bound. Core
     * workers may time out, so construction starts no threads and idle evaluators retain no workers.
     *
     * @param maxThreads positive core and maximum worker count
     * @param stackSize positive requested native stack size in bytes
     * @return a new independent executor
     * @throws IllegalArgumentException if either argument is less than one
     */
    @NotNull
    public static ThreadPoolExecutor executor(final int maxThreads, final long stackSize) {
        if (maxThreads < 1) {
            throw new IllegalArgumentException("maxThreads must be positive: " + maxThreads);
        }
        final ThreadPoolExecutor executor = new ThreadPoolExecutor(
                maxThreads,
                maxThreads,
                60L,
                TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(),
                factory(stackSize));
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }
}
