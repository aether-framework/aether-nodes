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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies text and syntax-tree pairing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParsedFileTest {

    @Test
    @DisplayName("rejects null and mismatched components")
    void validatesComponents() {
        final SourceText text = SourceText.of("mem:///a.tiny", "a");
        final SyntaxTree tree = parse(SourceText.of("mem:///other.tiny", "ab"));

        assertThatNullPointerException().isThrownBy(() -> new ParsedFile(null, tree)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> new ParsedFile(text, null)).withMessage("tree");
        assertThatIllegalArgumentException().isThrownBy(() -> new ParsedFile(text, tree))
                .withMessage("tree text length 2 differs from source text length 1");
    }

    @Test
    @DisplayName("compares syntax trees by identity and hashes only text")
    void comparesTreeIdentity() {
        final SourceText text = SourceText.of("mem:///a.tiny", "a + b");
        final SyntaxTree firstTree = parse(text);
        final SyntaxTree secondTree = parse(text);
        final ParsedFile first = new ParsedFile(text, firstTree);
        final ParsedFile equal = new ParsedFile(text, firstTree);
        final ParsedFile otherTree = new ParsedFile(text, secondTree);

        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal);
        assertThat(first).isNotEqualTo(otherTree);
        assertThat(first.hashCode()).isEqualTo(otherTree.hashCode());
        assertThat(first.toString()).isEqualTo("ParsedFile[mem:///a.tiny, 5 chars]");
    }

    /**
     * Parses one test-language source into a fresh tree.
     *
     * @param text the source text to parse
     * @return a fresh lossless syntax tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final SourceText text) {
        return HostTestLanguage.LANGUAGE.parse(
                SourceUnit.standalone(text), HostTestLanguage.LANGUAGE.newDiagnostics(), Cancellation.NONE);
    }
}
