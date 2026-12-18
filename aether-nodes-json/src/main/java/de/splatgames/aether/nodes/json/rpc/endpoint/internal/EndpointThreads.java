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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Creates consistently named endpoint platform and virtual threads from one JVM-wide sequence.
 *
 * <p>The endpoint name and role are included before the monotonically increasing number, making concurrent endpoint
 * traces distinguishable without identity hashes. Returned builders and platform threads are unstarted. The class is
 * stateless apart from its atomic sequence and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EndpointThreads {

    /**
     * First unused JVM-wide endpoint thread number.
     */
    @NotNull
    private static final AtomicLong NEXT_NUMBER = new AtomicLong(1);

    /**
     * Prevents construction of the factory container.
     */
    private EndpointThreads() {
    }

    /**
     * Creates one unstarted platform thread.
     *
     * @param endpoint the endpoint name embedded in the thread name
     * @param role the thread role embedded in the thread name
     * @param daemon whether the thread is a daemon
     * @param body the thread body
     * @return a newly allocated unstarted platform thread
     * @throws NullPointerException if {@code endpoint}, {@code role}, or {@code body} is {@code null}
     */
    @NotNull
    public static Thread platform(@NotNull final String endpoint,
            @NotNull final String role,
            final boolean daemon,
            @NotNull final Runnable body) {
        Objects.requireNonNull(body, "body");
        return Thread.ofPlatform()
                .name(nextName(endpoint, role))
                .daemon(daemon)
                .unstarted(body);
    }

    /**
     * Creates a virtual-thread builder whose next thread has a unique endpoint role name.
     *
     * @param endpoint the endpoint name embedded in the thread name
     * @param role the thread role embedded in the thread name
     * @return a new virtual-thread builder with its complete name configured
     * @throws NullPointerException if {@code endpoint} or {@code role} is {@code null}
     */
    @NotNull
    public static Thread.Builder.OfVirtual virtual(@NotNull final String endpoint,
            @NotNull final String role) {
        return Thread.ofVirtual().name(nextName(endpoint, role));
    }

    /**
     * Creates a factory of uniquely named platform threads.
     *
     * @param endpoint the endpoint name embedded in each thread name
     * @param role the thread role embedded in each thread name
     * @param daemon whether produced threads are daemons
     * @return a thread-safe factory allocating from the JVM-wide sequence
     * @throws NullPointerException if {@code endpoint} or {@code role} is {@code null}
     */
    @NotNull
    public static ThreadFactory factory(@NotNull final String endpoint,
            @NotNull final String role,
            final boolean daemon) {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(role, "role");
        return (final Runnable body) -> platform(endpoint, role, daemon, body);
    }

    /**
     * Allocates one complete thread name.
     *
     * @param endpoint the endpoint name
     * @param role the role name
     * @return a unique name with the next positive sequence number
     * @throws NullPointerException if {@code endpoint} or {@code role} is {@code null}
     */
    @NotNull
    private static String nextName(@NotNull final String endpoint, @NotNull final String role) {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(role, "role");
        return "aether-rpc-" + endpoint + '-' + role + '-' + NEXT_NUMBER.getAndIncrement();
    }
}
