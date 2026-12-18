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

package de.splatgames.aether.nodes.syntax.green;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.BAD;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.LIST;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.NUMBER;
import static de.splatgames.aether.nodes.syntax.green.GreenFixtures.WHITESPACE;

/**
 * Fuzzes bounded interning for structural transparency and small-node identity sharing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenCacheFuzzTest {

    @FuzzTest
    @DisplayName("interning preserves complete observable structure")
    void interningPreservesStructure(@NotNull final FuzzedDataProvider data) {
        final int maximum = data.consumeInt(16, 64);
        final int arity = data.consumeInt(0, 8);
        final String[] texts = new String[arity];
        final SyntaxKind[] kinds = new SyntaxKind[arity];
        for (int index = 0; index < arity; index++) {
            texts[index] = data.consumeString(16);
            kinds[index] = data.consumeBoolean() ? BAD : NUMBER;
        }
        final GreenCache cache = GreenCache.withMaxEntries(maximum);
        final GreenNode first = build(cache, kinds, texts);
        final GreenNode second = build(cache, kinds, texts);

        if (!first.isEquivalentTo(second)) {
            throw new AssertionError("interning changed green structure");
        }
        if (!first.text().equals(second.text()) || first.textLength() != second.textLength()) {
            throw new AssertionError("interning changed green text");
        }
        if (first.containsError() != second.containsError()) {
            throw new AssertionError("interning changed the error flag");
        }
        if (arity <= 3 && first != second) {
            throw new AssertionError("eligible roots were not interned without a cache clear");
        }
        if (arity > 3 && first == second) {
            throw new AssertionError("wide roots were interned");
        }
        if (cache.entryCount() > maximum + 1) {
            throw new AssertionError("bounded cache exceeded one call's possible additions");
        }

        assertClearsAndReinterns(cache, maximum, data);
    }

    /**
     * Fills a bounded cache through every table, observes its next-call clear, and verifies reinterning afterwards.
     *
     * @param cache the bounded cache to exercise
     * @param maximum the inclusive clearing threshold configured for {@code cache}
     * @param data fuzz input used for token and trivia text
     */
    private static void assertClearsAndReinterns(@NotNull final GreenCache cache, final int maximum,
                                                 @NotNull final FuzzedDataProvider data) {
        final String text = "retained:" + data.consumeString(16);
        final List<GreenTrivia> leading = List.of(new GreenTrivia(WHITESPACE, "leading:" + data.consumeString(16)));
        final List<GreenTrivia> trailing = List.of(
                new GreenTrivia(WHITESPACE, "trailing:" + data.consumeString(16)));
        final GreenToken beforeClear = cache.token(NUMBER, text, leading, trailing);

        for (int index = 0; cache.entryCount() < maximum; index++) {
            final GreenToken filler = cache.token(
                    NUMBER,
                    "filler:" + index,
                    List.of(new GreenTrivia(WHITESPACE, "filler-leading:" + index)),
                    List.of(new GreenTrivia(WHITESPACE, "filler-trailing:" + index)));
            if (filler == beforeClear) {
                throw new AssertionError("distinct filler token reused the original identity");
            }
        }
        final GreenToken afterClear = cache.token(
                NUMBER,
                "after-clear:" + data.consumeString(16),
                List.of(new GreenTrivia(WHITESPACE, "after-leading:" + data.consumeString(16))),
                List.of(new GreenTrivia(WHITESPACE, "after-trailing:" + data.consumeString(16))));
        final GreenToken afterReinterning = cache.token(NUMBER, text, leading, trailing);
        final GreenNode first = cache.node(LIST, List.of(afterReinterning));
        final GreenNode second = cache.node(LIST, List.of(afterReinterning));

        if (beforeClear == afterReinterning) {
            throw new AssertionError("bounded cache retained a token across its clearing threshold");
        }
        if (afterClear.isEquivalentTo(afterReinterning)) {
            throw new AssertionError("distinct tokens became structurally equivalent");
        }
        if (!beforeClear.isEquivalentTo(afterReinterning)
                || !beforeClear.text().equals(afterReinterning.text())
                || beforeClear.textLength() != afterReinterning.textLength()
                || beforeClear.containsError() != afterReinterning.containsError()) {
            throw new AssertionError("reinterning changed token structure");
        }
        if (first != second) {
            throw new AssertionError("eligible roots were not interned after a cache clear");
        }
        if (cache.entryCount() >= maximum) {
            throw new AssertionError("bounded cache did not clear before the final token call");
        }
    }

    /**
     * Builds one root through the supplied cache from generated immutable inputs.
     *
     * @param cache the shared bounded cache
     * @param kinds token kinds in child order
     * @param texts exact token texts in child order
     * @return the resulting root
     */
    @NotNull
    private static GreenNode build(@NotNull final GreenCache cache, @NotNull final SyntaxKind[] kinds,
                                   @NotNull final String[] texts) {
        final ArrayList<GreenToken> children = new ArrayList<>(texts.length);
        for (int index = 0; index < texts.length; index++) {
            children.add(cache.token(kinds[index], texts[index], List.of(), List.of()));
        }
        return cache.node(LIST, children);
    }
}
