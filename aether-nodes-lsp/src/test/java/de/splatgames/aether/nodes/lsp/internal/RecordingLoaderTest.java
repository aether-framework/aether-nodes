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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies which files a session remembers as read.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RecordingLoaderTest {

    /**
     * File with a text.
     */
    @NotNull
    private static final VfsPath PRESENT = VfsPath.of("file:///ws/b.tiny");

    /**
     * File that does not exist.
     */
    @NotNull
    private static final VfsPath MISSING = VfsPath.of("file:///ws/a.tiny");

    /**
     * File that cannot be read.
     */
    @NotNull
    private static final VfsPath DENIED = VfsPath.of("file:///ws/c.tiny");

    @Test
    @DisplayName("found and missing files are remembered in order until they are forgotten, failures are not")
    void remembersAnswers() {
        final LoadedFile text = new LoadedFile(SourceText.of(PRESENT.value(), "abc"), List.of());
        final RecordingLoader loader = new RecordingLoader((path, cancellation) -> {
            if (path.equals(DENIED)) {
                throw new SecurityException("denied");
            }
            return path.equals(PRESENT) ? text : null;
        });

        assertThat(loader.disk().load(PRESENT, Cancellation.NONE)).isSameAs(text);
        assertThat(loader.readFiles()).as("a direct read is not one of the host").isEmpty();
        assertThat(loader.load(PRESENT, Cancellation.NONE)).isSameAs(text);
        assertThat(loader.load(MISSING, Cancellation.NONE)).isNull();
        assertThatThrownBy(() -> loader.load(DENIED, Cancellation.NONE)).hasMessage("denied");
        assertThat(loader.readFiles()).containsExactly(MISSING, PRESENT);

        loader.forget(List.of(MISSING, DENIED));
        assertThat(loader.readFiles()).containsExactly(PRESENT);
    }

    @Test
    @DisplayName("missing arguments are rejected")
    void rejectsNull() {
        assertThatThrownBy(() -> new RecordingLoader(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("disk");
        assertThatThrownBy(() -> new RecordingLoader((path, cancellation) -> null).forget(null))
                .isInstanceOf(NullPointerException.class).hasMessage("paths");
    }
}
