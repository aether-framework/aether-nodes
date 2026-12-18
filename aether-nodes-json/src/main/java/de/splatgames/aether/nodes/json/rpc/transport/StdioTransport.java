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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.NotNull;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Objects;

/**
 * Claims process standard input and output once for framed protocol traffic.
 *
 * <p>Claiming flushes the current {@link System#out}, opens file descriptors zero and one directly, redirects later
 * {@code System.out} writes to {@link System#err}, and replaces {@link System#in} with an empty stream. The change
 * lasts
 * for the JVM lifetime and a second claim always fails, even after the returned transport is closed. Direct descriptor
 * output is required because {@link java.io.PrintStream} records rather than throws write failures.
 *
 * <p>The returned {@link StreamTransport} is thread-safe. Closing it closes descriptors zero and one. Closing standard
 * input does not necessarily wake a thread already blocked in a native stdin read; that receive returns {@code null}
 * only after the peer writes or closes its end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StreamTransport
 */
public final class StdioTransport {

    /**
     * Guards the irreversible process-wide claim.
     */
    @NotNull
    private static final Object CLAIM_LOCK = new Object();

    /**
     * Records that the process descriptors have already been claimed.
     */
    private static boolean claimed;

    /**
     * Prevents construction of the process-wide factory container.
     */
    private StdioTransport() {
    }

    /**
     * Claims standard input and output with content-length framing and default limits.
     *
     * @return the sole transport owning descriptors zero and one
     * @throws IllegalStateException if standard input and output were already claimed
     */
    @NotNull
    public static MessageTransport claim() {
        return claim(Framing.CONTENT_LENGTH, TransportLimits.defaults());
    }

    /**
     * Claims standard input and output with explicit framing and limits.
     *
     * @param framing the frame grammar used in both directions
     * @param limits the receive-side bounds
     * @return the sole transport owning descriptors zero and one
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if standard input and output were already claimed
     */
    @NotNull
    public static MessageTransport claim(@NotNull final Framing framing,
            @NotNull final TransportLimits limits) {
        Objects.requireNonNull(framing, "framing");
        Objects.requireNonNull(limits, "limits");
        synchronized (CLAIM_LOCK) {
            if (claimed) {
                throw new IllegalStateException("standard input and output are already claimed");
            }
            System.out.flush();
            final FileInputStream in = new FileInputStream(FileDescriptor.in);
            final FileOutputStream out = new FileOutputStream(FileDescriptor.out);
            System.setOut(System.err);
            System.setIn(InputStream.nullInputStream());
            claimed = true;
            return StreamTransport.of(in, out, framing, limits);
        }
    }
}
