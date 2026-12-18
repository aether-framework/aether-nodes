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

package de.splatgames.aether.nodes.driver.cache;

import org.jetbrains.annotations.NotNull;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Holds or probes a cache lock in a child JVM for cross-process tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LockHolderMain {

    /**
     * Prevents construction of the child-JVM entry point.
     */
    private LockHolderMain() {
    }

    /**
     * Tries the named lock, reports {@code locked} or {@code busy}, and optionally waits for one release line.
     *
     * @param args lock path followed by {@code hold} or {@code try}
     * @throws Exception if the test protocol or file operation fails
     */
    public static void main(@NotNull final String @NotNull [] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("expected lock path and mode");
        }
        final Path path = Path.of(args[0]);
        try (FileChannel channel = FileChannel.open(
                path, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            final FileLock acquired;
            try {
                acquired = channel.tryLock();
            } catch (final OverlappingFileLockException _) {
                System.out.println("busy");
                System.out.flush();
                return;
            }
            if (acquired == null) {
                System.out.println("busy");
                System.out.flush();
                return;
            }
            try (FileLock lock = acquired) {
                System.out.println("locked");
                System.out.flush();
                if (args[1].equals("hold")) {
                    final BufferedReader input = new BufferedReader(
                            new InputStreamReader(System.in, StandardCharsets.UTF_8));
                    input.readLine();
                }
            }
        }
    }
}
