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

package de.splatgames.aether.nodes.benchmarks.process;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/**
 * Writes a requested byte count for process benchmark children without allocating the complete payload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExecBenchmarkChild {

    /**
     * Output write chunk.
     */
    private static final int CHUNK_BYTES = 8_192;

    /**
     * Prevents construction of the command-line helper.
     */
    private ExecBenchmarkChild() {
    }

    /**
     * Writes exactly the byte count in the first argument to standard output.
     *
     * @param arguments one non-negative decimal byte count
     * @throws IOException if standard output cannot be written
     */
    public static void main(@NotNull final String @NotNull [] arguments) throws IOException {
        final long total = Long.parseLong(arguments[0]);
        final byte[] chunk = new byte[CHUNK_BYTES];
        long written = 0L;
        while (written < total) {
            final int length = (int) Math.min(chunk.length, total - written);
            System.out.write(chunk, 0, length);
            written += length;
        }
        System.out.flush();
    }
}
