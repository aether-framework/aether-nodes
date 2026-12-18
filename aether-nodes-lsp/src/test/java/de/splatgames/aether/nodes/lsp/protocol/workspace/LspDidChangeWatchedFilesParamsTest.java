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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered copied watched-file event lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDidChangeWatchedFilesParamsTest {

    @Test
    @DisplayName("watched-files parameters copy, preserve, and bound their event list")
    void copiesAndBoundsEvents() {
        final List<LspFileEvent> source = new ArrayList<>();
        source.add(new LspFileEvent("file:///1", LspFileEvent.CREATED));
        final LspDidChangeWatchedFilesParams value = new LspDidChangeWatchedFilesParams(source);
        source.add(new LspFileEvent("file:///2", LspFileEvent.CHANGED));

        assertAll(
                () -> assertThat(value.changes()).hasSize(1),
                () -> assertThatThrownBy(() -> value.changes().add(
                                new LspFileEvent("file:///3", LspFileEvent.DELETED)))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(LspDidChangeWatchedFilesParams.CODEC.decode(
                                LspDidChangeWatchedFilesParams.CODEC.encode(value)))
                        .isEqualTo(value),
                () -> assertThat(new LspDidChangeWatchedFilesParams(List.of(
                                new LspFileEvent("1", 1),
                                new LspFileEvent("2", 1),
                                new LspFileEvent("3", 1),
                                new LspFileEvent("4", 1))).toString())
                        .contains("...(4 items)"));
    }

    @Test
    @DisplayName("watched-files descriptions bound document-sized event URIs")
    void boundsDocumentSizedEventUri() {
        final LspDidChangeWatchedFilesParams value = new LspDidChangeWatchedFilesParams(
                List.of(new LspFileEvent("x".repeat(1_000_000), LspFileEvent.CREATED)));

        assertThat(value.toString()).hasSizeLessThan(400);
    }
}
