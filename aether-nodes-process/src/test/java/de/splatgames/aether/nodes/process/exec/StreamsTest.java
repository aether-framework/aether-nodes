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

package de.splatgames.aether.nodes.process.exec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies output routing values and destination separation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StreamsTest {

    @Test
    @DisplayName("capture is shared and distinct file destinations are retained")
    void createsRoutingValues() {
        final Path stdout = Path.of("out.txt");
        final Path stderr = Path.of("err.txt");
        final Streams.ToFiles files = (Streams.ToFiles) Streams.toFiles(stdout, stderr);
        assertAll(
                () -> assertThat(Streams.capture()).isSameAs(Streams.capture()),
                () -> assertThat(files.stdout()).isEqualTo(stdout),
                () -> assertThat(files.stderr()).isEqualTo(stderr));
    }

    @Test
    @DisplayName("aliased and null file destinations are rejected")
    void rejectsInvalidDestinations() {
        final Path same = Path.of("output.txt");
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Streams.toFiles(same, Path.of("a", "..", "output.txt")))
                        .withMessageContaining("different"),
                () -> assertThatNullPointerException().isThrownBy(() -> Streams.toFiles(null, same)),
                () -> assertThatNullPointerException().isThrownBy(() -> Streams.toFiles(same, null)));
    }
}
