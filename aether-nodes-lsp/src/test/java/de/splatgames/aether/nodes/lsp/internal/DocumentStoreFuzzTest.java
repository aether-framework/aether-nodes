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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentItem;
import de.splatgames.aether.nodes.lsp.protocol.document.LspVersionedTextDocumentIdentifier;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes ordered incremental document changes against a direct line-map splice reference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocumentStoreFuzzTest {

    /**
     * Text fragments used for initial documents and replacements.
     */
    @NotNull
    private static final List<String> FRAGMENTS = List.of(
            "a", "b", "\r", "\n", "\uD801", "\uDC00", "́", "é");

    /**
     * Maximum initial fragments.
     */
    private static final int MAX_INITIAL_FRAGMENTS = 31;

    /**
     * Maximum changes in one notification.
     */
    private static final int MAX_CHANGES = 8;

    @FuzzTest
    @DisplayName("incremental changes match a direct clamped-splice reference")
    void incrementalChangesMatchReference(@NotNull final byte[] data) {
        final Input input = new Input(data);
        final String initial = input.text(input.read() & MAX_INITIAL_FRAGMENTS);
        final int count = 1 + (input.read() & (MAX_CHANGES - 1));
        final List<LspContentChange> changes = new ArrayList<>(count);
        String expected = initial;
        for (int index = 0; index < count; index++) {
            final int flags = input.read();
            final String replacement = input.text(input.read() & 3);
            if ((flags & 1) != 0) {
                changes.add(new LspContentChange(null, replacement));
                expected = replacement;
                continue;
            }
            final LspPosition start = new LspPosition(input.read() & 15, input.read() & 31);
            final LspPosition end = new LspPosition(input.read() & 15, input.read() & 31);
            changes.add(new LspContentChange(new LspRange(start, end), replacement));
            final SourceText intermediate = SourceText.of("reference", expected);
            final int startOffset = intermediate.lines().offsetOf(
                    start.line(), start.character(), ColumnUnit.UTF16);
            final int endOffset = intermediate.lines().offsetOf(
                    end.line(), end.character(), ColumnUnit.UTF16);
            final int clampedEnd = Math.max(startOffset, endOffset);
            expected = expected.substring(0, startOffset) + replacement + expected.substring(clampedEnd);
        }

        final String uri = "file:///fuzz.tiny";
        final VfsPath path = DocumentUris.toPath(uri);
        final DocumentStore store = new DocumentStore((code, args) -> {
        });
        store.open(new LspDidOpenParams(new LspTextDocumentItem(uri, "tiny", 1, initial)));

        final DocumentStore.ChangeResult translated = store.changeResult(new LspDidChangeParams(
                new LspVersionedTextDocumentIdentifier(uri, 2), changes));

        assertThat(translated).isNotNull();
        assertThat(store.find(path).text().asString()).isEqualTo(expected);
        assertThat(applyReplacements(initial, translated.replacements())).isEqualTo(expected);
    }

    /**
     * Applies sequential replacement metadata against one old-text oracle.
     */
    @NotNull
    private static String applyReplacements(@NotNull final String initial,
                                            @NotNull final List<@NotNull TextReplacement> replacements) {
        String current = initial;
        for (final TextReplacement replacement : replacements) {
            current = replacement.applyTo(current);
        }
        return current;
    }

    /**
     * Reads bounded unsigned bytes and text fragments, returning zero after exhaustion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Input {

        /**
         * Exact fuzz bytes.
         */
        @NotNull
        private final byte[] data;

        /**
         * Next unread index.
         */
        private int index;

        /**
         * Captures one fuzz input.
         *
         * @param data exact bytes
         */
        private Input(@NotNull final byte[] data) {
            this.data = Objects.requireNonNull(data, "data");
        }

        /**
         * Reads one unsigned byte or zero after exhaustion.
         *
         * @return unsigned byte
         */
        private int read() {
            if (this.index >= this.data.length) {
                return 0;
            }
            return Byte.toUnsignedInt(this.data[this.index++]);
        }

        /**
         * Decodes a bounded number of text fragments.
         *
         * @param length fragment count
         * @return decoded UTF-16 text
         */
        @NotNull
        private String text(final int length) {
            final StringBuilder result = new StringBuilder(length);
            for (int fragment = 0; fragment < length; fragment++) {
                result.append(FRAGMENTS.get(this.read() & 7));
            }
            return result.toString();
        }
    }
}
