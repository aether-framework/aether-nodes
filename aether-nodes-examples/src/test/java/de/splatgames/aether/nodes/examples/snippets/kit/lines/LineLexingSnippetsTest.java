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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies every result comment in the lossless line-lexing snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineLexingSnippetsTest {

    @Test
    @DisplayName("keeps continuation and line trivia while preserving physical text")
    void preservesLosslessKindsAndText() {
        final LineLexingSnippets.Result result = LineLexingSnippets.lineLexingLossless();

        assertAll(
                () -> assertEquals(List.of(
                        LineLexingSnippets.Kind.IDENT,
                        LineLexingSnippets.Kind.WS,
                        LineLexingSnippets.Kind.EQ,
                        LineLexingSnippets.Kind.WS,
                        LineLexingSnippets.Kind.IDENT,
                        LineLexingSnippets.Kind.CONT,
                        LineLexingSnippets.Kind.WS,
                        LineLexingSnippets.Kind.IDENT,
                        LineLexingSnippets.Kind.NEWLINE,
                        LineLexingSnippets.Kind.EOF), result.kinds()),
                () -> assertEquals("k = a\\\n  b\n", result.physicalText()));
    }

    @Test
    @DisplayName("rejects null lossless-route result components")
    void rejectsNullResultComponents() {
        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> new LineLexingSnippets.Result(null, "text")),
                () -> assertThrows(NullPointerException.class,
                        () -> new LineLexingSnippets.Result(Collections.singletonList(null), "text")),
                () -> assertThrows(NullPointerException.class,
                        () -> new LineLexingSnippets.Result(List.of(LineLexingSnippets.Kind.EOF), null)));
    }
}
