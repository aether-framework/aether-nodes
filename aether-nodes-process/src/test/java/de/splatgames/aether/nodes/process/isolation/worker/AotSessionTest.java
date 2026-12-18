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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies one-launch AOT options, exit grace, and terminal callback idempotence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AotSessionTest {

    /**
     * Temporary cache and worker directory.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("none and use sessions preserve the requested exit grace")
    void preservesExitGraceOutsideTraining() {
        final Path cacheFile = this.temporaryDirectory.resolve("cache.aot");
        final AotCache cache = AotCache.managed(this.temporaryDirectory.resolve("managed"));
        final AotSession use = AotSession.use(cache, "a".repeat(64), cacheFile);

        assertAll(
                () -> assertThat(AotSession.none().jvmOptions()).isEmpty(),
                () -> assertThat(AotSession.none().exitGrace(Duration.ofMillis(500)))
                        .isEqualTo(Duration.ofMillis(500)),
                () -> assertThat(use.jvmOptions()).containsExactly(
                        "-XX:AOTCache=" + cacheFile,
                        "-Xlog:aot*=warning:file=aot.log::filecount=0"),
                () -> assertThat(use.exitGrace(Duration.ofSeconds(31))).isEqualTo(Duration.ofSeconds(31)));
    }

    @Test
    @DisplayName("training sessions request a 30 second exit grace and publish once")
    void trainsAndFinishesIdempotently() throws Exception {
        final Path cacheDirectory = this.temporaryDirectory.resolve("managed");
        Files.createDirectories(cacheDirectory);
        final Path temporary = cacheDirectory.resolve("key.0123456789abcdef.aot.tmp");
        final Path finalFile = cacheDirectory.resolve("key.aot");
        final AotCache cache = AotCache.managed(cacheDirectory);
        final AotSession training = AotSession.train(cache, "b".repeat(64), temporary, finalFile);
        Files.write(temporary, new byte[]{1, 2, 3});

        training.finish(this.temporaryDirectory, 0);
        training.finish(this.temporaryDirectory, 1);

        assertAll(
                () -> assertThat(training.jvmOptions())
                        .containsExactly("-XX:AOTCacheOutput=" + temporary),
                () -> assertThat(training.exitGrace(Duration.ofMillis(500)))
                        .isEqualTo(Duration.ofSeconds(30)),
                () -> assertThat(training.exitGrace(Duration.ofSeconds(31)))
                        .isEqualTo(Duration.ofSeconds(31)),
                () -> assertThat(Files.readAllBytes(finalFile)).containsExactly(1, 2, 3),
                () -> assertThat(temporary).doesNotExist());
    }

    @Test
    @DisplayName("abandon wins over later finish and is idempotent")
    void abandonsIdempotently() throws Exception {
        final Path cacheDirectory = this.temporaryDirectory.resolve("managed");
        Files.createDirectories(cacheDirectory);
        final Path temporary = cacheDirectory.resolve("key.0123456789abcdef.aot.tmp");
        final Path finalFile = cacheDirectory.resolve("key.aot");
        final AotSession training = AotSession.train(
                AotCache.managed(cacheDirectory), "c".repeat(64), temporary, finalFile);
        Files.write(temporary, new byte[]{1});

        training.abandon();
        training.abandon();
        training.finish(this.temporaryDirectory, 0);

        assertThat(finalFile).doesNotExist();
    }
}
