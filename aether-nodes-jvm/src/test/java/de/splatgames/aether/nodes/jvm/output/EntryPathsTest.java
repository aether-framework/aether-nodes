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

package de.splatgames.aether.nodes.jvm.output;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies portable path validation and ZIP entry-name bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntryPathsTest {

    @Test
    @DisplayName("reports portable path violations in the documented order")
    void reportsPortableViolations() {
        assertThat(EntryPaths.violation("", 4_096)).isEqualTo("path is empty");
        assertThat(EntryPaths.violation("a".repeat(4_097), 4_096))
                .isEqualTo("more than 4096 UTF-16 units");
        assertThat(EntryPaths.violation("/a", 4_096)).isEqualTo("leading slash");
        assertThat(EntryPaths.violation("a\\b", 4_096)).isEqualTo("backslash");
        assertThat(EntryPaths.violation("a\0b", 4_096)).isEqualTo("NUL character");
        assertThat(EntryPaths.violation("a\ud800b", 4_096)).isEqualTo("unpaired surrogate");
        assertThat(EntryPaths.violation("a\udc00b", 4_096)).isEqualTo("unpaired surrogate");
        assertThat(EntryPaths.violation("a//b", 4_096)).isEqualTo("empty segment");
        assertThat(EntryPaths.violation("a/./b", 4_096)).isEqualTo("segment .");
        assertThat(EntryPaths.violation("a/../b", 4_096)).isEqualTo("segment ..");
        assertThat(EntryPaths.violation("a/", 4_096)).isEqualTo("empty segment");
    }

    @Test
    @DisplayName("accepts the path length boundary, valid surrogate pairs, and dotted segment text")
    void acceptsPortableBoundaries() {
        assertThat(EntryPaths.violation("a".repeat(4_096), 4_096)).isNull();
        assertThat(EntryPaths.violation("a/😀/a..b", 4_096)).isNull();
    }

    @Test
    @DisplayName("requireValid names the subject, path, and first violated rule")
    void requireValidNamesFailure() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EntryPaths.requireValid("a\\b", "resource path", 4_096))
                .withMessage("resource path \"a\\b\" is invalid: backslash");
    }

    @Test
    @DisplayName("accepts a ZIP entry name of exactly 65461 UTF-8 bytes")
    void acceptsEntryNameBoundary() {
        assertThatNoException().isThrownBy(() -> EntryPaths.requireEntryName("a".repeat(65_461), "resource path"));
        final String multibyte = "é".repeat(32_727) + "a".repeat(7);
        assertThat(EntryPaths.utf8Length(multibyte)).isEqualTo(65_461);
        assertThatNoException().isThrownBy(() -> EntryPaths.requireEntryName(multibyte, "resource path"));
    }

    @Test
    @DisplayName("rejects ASCII and multibyte ZIP entry names of 65462 UTF-8 bytes")
    void rejectsEntryNameOverBoundary() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EntryPaths.requireEntryName("a".repeat(65_462), "class file path"))
                .withMessage("class file path \"" + "a".repeat(80)
                        + "...\" is invalid: more than 65461 UTF-8 bytes");
        final String multibyte = "é".repeat(32_728) + ".class";
        assertThat(EntryPaths.utf8Length(multibyte)).isEqualTo(65_462);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EntryPaths.requireEntryName(multibyte, "class file path"))
                .withMessageStartingWith("class file path \"")
                .withMessageEndingWith("...\" is invalid: more than 65461 UTF-8 bytes");
    }

    @Test
    @DisplayName("truncates an oversized entry-name message before a surrogate pair")
    void truncatesMessageBeforeSurrogatePair() {
        final String path = "a".repeat(79) + "😀" + "a".repeat(65_400);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> EntryPaths.requireEntryName(path, "resource path"))
                .withMessage("resource path \"" + "a".repeat(79)
                        + "...\" is invalid: more than 65461 UTF-8 bytes");
    }

    @Test
    @DisplayName("counts one through four byte UTF-8 sequences exactly")
    void countsUtf8Bytes() {
        assertThat(EntryPaths.utf8Length("a")).isEqualTo(1);
        assertThat(EntryPaths.utf8Length("é")).isEqualTo(2);
        assertThat(EntryPaths.utf8Length("€")).isEqualTo(3);
        assertThat(EntryPaths.utf8Length("😀")).isEqualTo(4);
        assertThat(EntryPaths.utf8Length("aé€😀")).isEqualTo(10);
    }

    @Test
    @DisplayName("rejects null path and subject arguments")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> EntryPaths.violation(null, 1)).withMessage("path");
        assertThatNullPointerException()
                .isThrownBy(() -> EntryPaths.requireValid("a", null, 1))
                .withMessage("what");
        assertThatNullPointerException()
                .isThrownBy(() -> EntryPaths.requireEntryName(null, "path"))
                .withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> EntryPaths.utf8Length(null)).withMessage("path");
    }
}
