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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies allocation-free classification of shared modifier and reserved-word kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureWordsTest {

    @Test
    @DisplayName("all shared modifier spellings classify as modifiers")
    void classifiesModifiers() {
        final List<String> modifiers = List.of(
                "public", "protected", "private", "static", "abstract", "native", "synchronized",
                "transient", "volatile", "strictfp", "default");
        for (final String modifier : modifiers) {
            assertThat(SignatureWords.classify(modifier, 0, modifier.length()))
                    .as(modifier)
                    .isSameAs(SignatureKind.MODIFIER);
            assertThat(SignatureWords.isModifier(modifier, 0, modifier.length())).as(modifier).isTrue();
        }
    }

    @Test
    @DisplayName("all reserved spellings without fixed kinds classify as reserved")
    void classifiesReservedWords() {
        final List<String> reserved = List.of(
                "assert", "break", "case", "catch", "const", "continue", "do", "else", "enum", "false", "for",
                "finally", "goto", "if", "import", "instanceof", "new", "null", "package", "return", "switch",
                "throw", "true", "try", "while", "_");
        for (final String word : reserved) {
            assertThat(SignatureWords.classify(word, 0, word.length()))
                    .as(word)
                    .isSameAs(SignatureKind.RESERVED);
        }
    }

    @Test
    @DisplayName("fixed keywords and contextual keywords remain unclassified")
    void leavesOtherWordsToVocabularyOrIdentifiers() {
        final List<String> words = List.of(
                "void", "boolean", "byte", "char", "short", "int", "long", "float", "double", "extends",
                "super", "throws", "final", "class", "interface", "implements", "this", "exports", "module",
                "non-sealed", "open", "opens", "permits", "provides", "record", "requires", "sealed", "to",
                "transitive", "uses", "var", "when", "with", "yield");
        for (final String word : words) {
            assertThat(SignatureWords.classify(word, 0, word.length())).as(word).isNull();
        }
    }

    @Test
    @DisplayName("classification compares only the selected source region")
    void classifiesARegion() {
        assertThat(SignatureWords.classify("xxpublicxx", 2, 8)).isSameAs(SignatureKind.MODIFIER);
        assertThat(SignatureWords.classify("xxassertxx", 2, 8)).isSameAs(SignatureKind.RESERVED);
    }

    @Test
    @DisplayName("invalid regions are rejected")
    void rejectsInvalidRegions() {
        assertThatThrownBy(() -> SignatureWords.classify(null, 0, 0))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("text");
        assertThatThrownBy(() -> SignatureWords.classify("word", -1, 2))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> SignatureWords.classify("word", 2, 1))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> SignatureWords.classify("word", 0, 5))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }
}
