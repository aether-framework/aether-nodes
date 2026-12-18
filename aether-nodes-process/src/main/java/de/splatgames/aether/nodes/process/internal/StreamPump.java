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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.function.LongConsumer;

/**
 * Starts bounded-stack platform daemon threads that continuously drain process streams.
 *
 * <p>A pump treats end-of-stream and input/output failure alike: it closes the input and invokes its completion
 * callback
 * exactly once. Process shutdown commonly closes a pipe while a reader is active, so an {@link IOException} is not
 * propagated. Virtual threads are deliberately avoided because process-pipe reads can pin carrier threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StreamPump {

    /**
     * Read chunk chosen to bound callback and copy granularity.
     */
    private static final int CHUNK_BYTES = 8_192;

    /**
     * Native stack reservation for one pump thread.
     */
    private static final long STACK_BYTES = 262_144L;

    /**
     * Prevents construction of the static utility.
     */
    private StreamPump() {
    }

    /**
     * Starts one platform daemon pump before returning.
     *
     * @param name the complete thread name
     * @param in the process stream to drain and close
     * @param buffer the bounded capture receiving each chunk
     * @param counted the callback receiving each read byte count
     * @param done the callback invoked exactly once after draining stops
     * @return the already started pump thread
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Thread start(@NotNull final String name,
            @NotNull final InputStream in,
            @NotNull final HeadTailBuffer buffer,
            @NotNull final LongConsumer counted,
            @NotNull final Runnable done) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(buffer, "buffer");
        Objects.requireNonNull(counted, "counted");
        Objects.requireNonNull(done, "done");
        final Thread thread = Thread.ofPlatform()
                .daemon()
                .name(name)
                .stackSize(STACK_BYTES)
                .unstarted(() -> pump(in, buffer, counted, done));
        thread.start();
        return thread;
    }

    /**
     * Drains one stream without allowing a pipe-close failure to skip completion.
     *
     * @param in the stream to drain
     * @param buffer the capture buffer
     * @param counted the byte counter callback
     * @param done the completion callback
     */
    private static void pump(@NotNull final InputStream in,
            @NotNull final HeadTailBuffer buffer,
            @NotNull final LongConsumer counted,
            @NotNull final Runnable done) {
        final byte[] chunk = new byte[CHUNK_BYTES];
        try (in) {
            while (!buffer.isFrozen()) {
                final int read = in.read(chunk);
                if (read < 0) {
                    break;
                }
                if (read > 0) {
                    buffer.append(chunk, 0, read);
                    counted.accept(read);
                }
            }
        } catch (final IOException ignored) {
            // A dying process routinely closes a pipe while the pump is blocked in read.
        } finally {
            done.run();
        }
    }
}
