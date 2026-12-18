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

package de.splatgames.aether.nodes.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies direct functional dumper invocation and checked failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArtifactDumperTest {

    @Test
    @DisplayName("a dumper lambda writes its artifact to the supplied destination")
    void writesArtifact() throws IOException {
        final ArtifactDumper<String> dumper = (artifact, out) -> out.append('[').append(artifact).append(']');
        final StringBuilder target = new StringBuilder();

        dumper.dump("ast", target);

        assertThat(target.toString()).isEqualTo("[ast]");
    }

    @Test
    @DisplayName("a checked dump failure propagates to a direct caller")
    void propagatesCheckedFailure() {
        final ArtifactDumper<String> dumper = (artifact, out) -> {
            throw new IOException("closed");
        };

        assertThatThrownBy(() -> dumper.dump("ast", new StringBuilder()))
                .isInstanceOf(IOException.class)
                .hasMessage("closed");
    }
}
