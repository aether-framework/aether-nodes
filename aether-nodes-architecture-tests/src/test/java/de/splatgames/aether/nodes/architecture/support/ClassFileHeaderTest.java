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

package de.splatgames.aether.nodes.architecture.support;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies unsigned decoding and bounded file reads of class-file headers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassFileHeaderTest {

    /**
     * Test-owned directory for header files.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("parses class-file header fields in big-endian order")
    void parsesBigEndianFields() {
        final ClassFileHeader header = ClassFileHeader.parse(new byte[]{
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45
        });

        assertThat(header).isEqualTo(new ClassFileHeader(0xCAFEBABEL, 0, 69));
        assertThat(header).isNotNull().extracting(ClassFileHeader::isClassFile).isEqualTo(true);
    }

    @Test
    @DisplayName("parses the preview-feature minor version as unsigned")
    void parsesPreviewMinor() {
        final ClassFileHeader header = ClassFileHeader.parse(new byte[]{
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE,
                (byte) 0xFF, (byte) 0xFF, 0, 0x45
        });

        assertThat(header).isEqualTo(new ClassFileHeader(0xCAFEBABEL, 65_535, 69));
    }

    @Test
    @DisplayName("ignores bytes after the fixed class-file header")
    void ignoresTrailingBytes() {
        final ClassFileHeader header = ClassFileHeader.parse(new byte[]{
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45,
                1, 2, 3, 4
        });

        assertThat(header).isEqualTo(new ClassFileHeader(0xCAFEBABEL, 0, 69));
    }

    @Test
    @DisplayName("returns null when fewer than eight header bytes are available")
    void returnsNullWhenShort() {
        assertThat(ClassFileHeader.parse(new byte[7])).isNull();
        assertThat(ClassFileHeader.parse(new byte[0])).isNull();
    }

    @Test
    @DisplayName("retains a wrong magic value for diagnostic reporting")
    void rejectsWrongMagic() {
        final ClassFileHeader header = ClassFileHeader.parse(new byte[]{0, 0, 0, 0, 0, 0, 0, 0x45});

        assertThat(header).isEqualTo(new ClassFileHeader(0, 0, 69));
        assertThat(header).isNotNull().extracting(ClassFileHeader::isClassFile).isEqualTo(false);
    }

    @Test
    @DisplayName("reads at most one class-file header from a file")
    void readsFromFile() throws IOException {
        final Path shortFile = this.directory.resolve("short.class");
        final Path classFile = this.directory.resolve("A.class");
        Files.write(shortFile, new byte[]{1, 2, 3});
        Files.write(classFile, new byte[]{
                (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0x45
        });

        assertThat(ClassFileHeader.read(shortFile)).isNull();
        assertThat(ClassFileHeader.read(classFile)).isEqualTo(new ClassFileHeader(0xCAFEBABEL, 0, 69));
    }

    @Test
    @DisplayName("wraps a header file read failure with the file path")
    void wrapsReadFailure() {
        assertThatThrownBy(() -> ClassFileHeader.read(this.directory))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("cannot read " + this.directory);
    }

    @Test
    @DisplayName("rejects null header inputs")
    void rejectsNull() {
        assertThatThrownBy(() -> ClassFileHeader.parse(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("prefix");
        assertThatThrownBy(() -> ClassFileHeader.read(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("file");
    }
}
