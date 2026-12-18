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

package de.splatgames.aether.nodes.emit.c;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.regex.Pattern;

/**
 * Fuzzes comment sanitization for inert grammar and code-point cardinality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CCommentsFuzzTest {

    /**
     * Complete grammar accepted inside one generated block comment.
     */
    @NotNull
    private static final Pattern COMMENT = Pattern.compile("/\\* [A-Za-z0-9 _.-]* \\*/");

    @FuzzTest
    @DisplayName("C block comments remain inert with one content character per input code point")
    void blockIsInert(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final String comment = CComments.block(text);
        if (!COMMENT.matcher(comment).matches()) {
            throw new AssertionError("generated C comment is not inert");
        }
        if (comment.length() != 6 + text.codePointCount(0, text.length())) {
            throw new AssertionError("generated C comment changed code-point cardinality");
        }
    }
}
