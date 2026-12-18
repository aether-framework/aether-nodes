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

package de.splatgames.aether.nodes.emit.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.lang.model.SourceVersion;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Java keyword, identifier, escape and qualified-name rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaNamesTest {

    /**
     * Complete release-25 keyword and literal-token set.
     */
    private static final List<String> KEYWORDS = List.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
            "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "null", "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
            "void", "volatile", "while", "_");

    @Test
    @DisplayName("isKeyword agrees with the JDK release-25 table")
    void matchesJdkKeywordTable() {
        for (final String keyword : KEYWORDS) {
            assertAll(
                    () -> assertThat(JavaNames.isKeyword(keyword)).as(keyword).isTrue(),
                    () -> assertThat(JavaNames.isKeyword(keyword))
                            .isEqualTo(SourceVersion.isKeyword(keyword, SourceVersion.RELEASE_25)));
        }
        for (int index = 0; index < 200; index++) {
            final String ordinary = "generatedName" + index;
            assertThat(JavaNames.isKeyword(ordinary))
                    .isEqualTo(SourceVersion.isKeyword(ordinary, SourceVersion.RELEASE_25));
        }
        assertThat(JavaNames.isKeyword("non-sealed")).isFalse();
    }

    @Test
    @DisplayName("restricted identifiers contain only the five type and method restrictions")
    void recognizesRestrictedIdentifiers() {
        assertAll(
                () -> assertThat(JavaNames.isRestrictedIdentifier("var")).isTrue(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("yield")).isTrue(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("record")).isTrue(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("sealed")).isTrue(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("permits")).isTrue(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("when")).isFalse(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("module")).isFalse(),
                () -> assertThat(JavaNames.isRestrictedIdentifier("non-sealed")).isFalse());
    }

    @Test
    @DisplayName("identifier validity excludes keywords ignorables malformed Unicode and bad starts")
    void validatesIdentifiers() {
        assertAll(
                () -> assertThat(JavaNames.isValidIdentifier("_")).isFalse(),
                () -> assertThat(JavaNames.isValidIdentifier("__")).isTrue(),
                () -> assertThat(JavaNames.isValidIdentifier("true")).isFalse(),
                () -> assertThat(JavaNames.isValidIdentifier("var")).isTrue(),
                () -> assertThat(JavaNames.isValidIdentifier("é")).isTrue(),
                () -> assertThat(JavaNames.isValidIdentifier("a​b")).isFalse(),
                () -> assertThat(JavaNames.isValidIdentifier("1a")).isFalse(),
                () -> assertThat(JavaNames.isValidIdentifier("\uD800")).isFalse(),
                () -> assertThat(JavaNames.isValidIdentifier("π2")).isTrue());
    }

    @Test
    @DisplayName("identifier applies the documented injective dollar escape")
    void escapesIdentifiers() {
        final String unchanged = new String("count");
        assertAll(
                () -> assertThat(JavaNames.identifier(unchanged)).isSameAs(unchanged),
                () -> assertThat(JavaNames.identifier("")).isEqualTo("$"),
                () -> assertThat(JavaNames.identifier("$")).isEqualTo("$$"),
                () -> assertThat(JavaNames.identifier("$$")).isEqualTo("$$$$"),
                () -> assertThat(JavaNames.identifier("class")).isEqualTo("class$"),
                () -> assertThat(JavaNames.identifier("class$")).isEqualTo("class$$"),
                () -> assertThat(JavaNames.identifier("a b")).isEqualTo("a$20$b"),
                () -> assertThat(JavaNames.identifier("a$b")).isEqualTo("a$$b"),
                () -> assertThat(JavaNames.identifier("2nd")).isEqualTo("$32$nd"),
                () -> assertThat(JavaNames.identifier("a\u0000b")).isEqualTo("a$0$b"),
                () -> assertThat(JavaNames.identifier("record")).isEqualTo("record$"),
                () -> assertThat(JavaNames.identifier("when")).isEqualTo("when"),
                () -> assertThat(JavaNames.identifier("😀")).isEqualTo("$1F600$"),
                () -> assertThat(JavaNames.identifier("\uD800")).isEqualTo("$D800$"));
    }

    @Test
    @DisplayName("requireQualifiedName accepts valid segments including restricted identifiers")
    void acceptsQualifiedNames() {
        assertThatNoException().isThrownBy(() -> JavaNames.requireQualifiedName("a.var.π"));
    }

    @Test
    @DisplayName("requireQualifiedName rejects empty keyword and malformed segments with their index")
    void rejectsInvalidQualifiedNames() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaNames.requireQualifiedName("a..b"))
                        .withMessage("a..b is not a qualified Java name: segment 1 \"\" is not a valid identifier"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaNames.requireQualifiedName("a.")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaNames.requireQualifiedName(".a")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaNames.requireQualifiedName("")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaNames.requireQualifiedName("a.class"))
                        .withMessageContaining("segment 1 \"class\""));
    }

    @Test
    @DisplayName("name operations reject null values by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JavaNames.isKeyword(null))
                        .withMessage("word"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaNames.isRestrictedIdentifier(null))
                        .withMessage("word"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaNames.isValidIdentifier(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaNames.identifier(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> JavaNames.requireQualifiedName(null))
                        .withMessage("name"));
    }
}
