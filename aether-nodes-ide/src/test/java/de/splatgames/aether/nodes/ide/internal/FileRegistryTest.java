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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies dense concurrent virtual-file registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileRegistryTest {

    @Test
    @DisplayName("assigns stable dense identifiers and supports both lookup directions")
    void assignsDenseIds() {
        final FileRegistry registry = new FileRegistry();
        final VfsPath first = VfsPath.of("mem:///b");
        final VfsPath second = VfsPath.of("mem:///a");

        assertThat(registry.find(first)).isNull();
        assertThat(registry.assign(first)).isEqualTo(new FileId(0));
        assertThat(registry.assign(second)).isEqualTo(new FileId(1));
        assertThat(registry.assign(first)).isEqualTo(new FileId(0));
        assertThat(registry.find(second)).isEqualTo(new FileId(1));
        assertThat(registry.path(new FileId(0))).isEqualTo(first);
        assertThat(registry.path(new FileId(99))).isNull();
    }

    @Test
    @DisplayName("publishes one assignment under concurrent first access")
    void assignsConcurrently() throws Exception {
        final FileRegistry registry = new FileRegistry();
        final VfsPath path = VfsPath.of("mem:///shared");
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final List<Future<FileId>> futures = new ArrayList<>();
            for (int index = 0; index < 32; index++) {
                futures.add(executor.submit(() -> registry.assign(path)));
            }
            for (final Future<FileId> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isEqualTo(new FileId(0));
            }
        }
        assertThat(registry.assign(VfsPath.of("mem:///next"))).isEqualTo(new FileId(1));
    }

    @Test
    @DisplayName("rejects null lookup and assignment values")
    void rejectsNulls() {
        final FileRegistry registry = new FileRegistry();

        assertThatNullPointerException().isThrownBy(() -> registry.assign(null)).withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> registry.find(null)).withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> registry.path(null)).withMessage("file");
    }
}
