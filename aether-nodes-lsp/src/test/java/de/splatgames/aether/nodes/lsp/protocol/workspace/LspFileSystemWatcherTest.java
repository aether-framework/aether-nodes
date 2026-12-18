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
package de.splatgames.aether.nodes.lsp.protocol.workspace;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies watched-file glob and custom kind behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspFileSystemWatcherTest {

    @Test
    @DisplayName("watcher omits default kind and accepts any non-negative custom value")
    void handlesCustomWatchKind() {
        final LspFileSystemWatcher minimal = new LspFileSystemWatcher("**/*.lang", null);
        final LspFileSystemWatcher custom = new LspFileSystemWatcher("**/*.lang", 8);

        assertAll(
                () -> assertThat(Json.write(LspFileSystemWatcher.CODEC.encode(minimal)))
                        .isEqualTo("{\"globPattern\":\"**/*.lang\"}"),
                () -> assertThat(LspFileSystemWatcher.CODEC.decode(LspFileSystemWatcher.CODEC.encode(custom)))
                        .isEqualTo(custom),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspFileSystemWatcher("x", -1))
                        .withMessage("kind must be non-negative: -1"));
    }

    @Test
    @DisplayName("watcher rejects relative-pattern objects because only string patterns are represented")
    void rejectsRelativePatternObject() {
        assertThatThrownBy(() -> LspFileSystemWatcher.CODEC.decode(Json.parse(
                        "{\"globPattern\":{\"baseUri\":\"file:///x\",\"pattern\":\"*.lang\"}}")))
                .isInstanceOf(JsonDecodeException.class)
                .hasMessage("expected a string, found an object at /globPattern");
    }
}
