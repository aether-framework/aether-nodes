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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.isolation.SilentMain;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.AotSession;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies adaptation of child-process state to the worker-process contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChildWorkerProcessTest {

    /**
     * Temporary directory owned by the child-process fixture.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("exitCode reports illegal state while the child JVM is alive")
    void mapsLiveProcessExitValueToIllegalState() throws Exception {
        final Path executable = Path.of(System.getProperty("java.home"), "bin", "java");
        final Process child = new ProcessBuilder(
                executable.toString(),
                "-cp",
                ClassPath.current().joined(),
                SilentMain.class.getName())
                .directory(this.temporaryDirectory.toFile())
                .start();
        final ChildWorkerProcess worker = new ChildWorkerProcess(child, this.temporaryDirectory,
                IsolationLimits.defaults(), AotSession.none());
        try {
            assertThat(child.isAlive()).isTrue();
            assertThat(worker.exitGrace(Duration.ofMillis(500))).isEqualTo(Duration.ofMillis(500));
            assertThatIllegalStateException().isThrownBy(worker::exitCode);
        } finally {
            worker.kill(Duration.ofSeconds(5));
            assertThat(worker.awaitExit(Duration.ofSeconds(60))).isTrue();
            worker.release();
        }
    }
}
