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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies level-one file loading, byte decoding and loading diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageFileTest {

    @Test
    @DisplayName("UTF-8 file parses with its normalized resource identity")
    void parsesUtf8File(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("tiny.txt");
        Files.writeString(file, "a + b", StandardCharsets.UTF_8);

        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parseFile(file);

        assertAll(
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("a + b"),
                () -> assertThat(result.unit().resource()).isEqualTo(ResourceId.file(file)),
                () -> assertThat(result.unit().name()).isEqualTo(file.toString()),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE));
    }

    @Test
    @DisplayName("missing file returns AN0001 with no source unit")
    void reportsMissingFile(@NotNull @TempDir final Path temp) {
        final Path file = temp.resolve("missing.txt");

        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parseFile(file);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly(SourceCodes.CANNOT_READ.id()),
                () -> assertThat(result.unit()).isNull(),
                () -> assertThat(result.tokens()).isNull(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.sources().size()).isZero(),
                () -> assertThat(result.render()).isNotEmpty());
    }

    @Test
    @DisplayName("invalid UTF-8 returns AN0003")
    void reportsMalformedUtf8(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("malformed.txt");
        Files.write(file, new byte[]{0x61, (byte) 0xC3, 0x28});

        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parseFile(file);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.MALFORMED_INPUT.id()),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.unit()).isNull());
    }

    @Test
    @DisplayName("failed load replacement is ignored by the level-one file entry")
    void ignoresFailedLoadReplacement(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("failed-replacement.txt");
        Files.write(file, new byte[]{0x61, (byte) 0xC3, 0x28});
        final Language language = LanguageTestSupport.builder()
                .loader(SourceLoader.strict().withReplacementOnFailure(true))
                .build();

        final LanguageResult<SyntaxTree> result = language.parseFile(file);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.MALFORMED_INPUT.id()),
                () -> assertThat(result.unit()).isNull(),
                () -> assertThat(result.tokens()).isNull(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID));
    }

    @Test
    @DisplayName("replacement loader reports AN0005 and parses replacement text")
    void reportsReplacementWarning(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("replacement.txt");
        Files.write(file, new byte[]{0x61, (byte) 0xC3, 0x28});
        final de.splatgames.aether.nodes.lex.Lexer replacementLexer = context -> {
            context.advanceCodePoint();
            return LanguageTestSupport.kind(LanguageTestSupport.TinyKind.IDENT);
        };
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, replacementLexer)
                .tree(LanguageTestSupport.kind(LanguageTestSupport.TinyKind.ROOT),
                        LanguageTestSupport.TinyGrammar::new,
                        LanguageTestSupport.TinyGrammar::file)
                .loader(SourceLoader.strict().withMalformedInput(MalformedInputPolicy.REPLACE))
                .build();

        final LanguageResult<SyntaxTree> result = language.parseFile(file);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.MALFORMED_INPUT_REPLACED.id()),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("a�("));
    }

    @Test
    @DisplayName("file parsing converts a unit length limit failure into AN0011")
    void convertsFileUnitLimitFailure(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("over-limit.txt");
        Files.writeString(file, "abcde", StandardCharsets.UTF_8);
        final Language language = LanguageTestSupport.builder()
                .sourceLimits(SourceLimits.defaults().withMaxUnitLength(4))
                .build();

        final LanguageResult<SyntaxTree> result = language.parseFile(file);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.SOURCE_UNIT_TOO_LONG.id()),
                () -> assertThat(result.unit()).isNull(),
                () -> assertThat(result.tokens()).isNull(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.sources().size()).isZero());
    }

    @Test
    @DisplayName("loader byte limit returns AN0002")
    void reportsFileSizeLimit(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("large.txt");
        Files.writeString(file, "abc", StandardCharsets.UTF_8);
        final Language language = LanguageTestSupport.builder()
                .loader(SourceLoader.strict().withMaxBytes(2))
                .build();

        final LanguageResult<SyntaxTree> result = language.parseFile(file);

        assertThat(result.diagnostics().codeIds()).containsExactly(SourceCodes.SOURCE_TOO_LARGE.id());
    }

    @Test
    @DisplayName("strict loader strips a UTF-8 byte-order mark and records its byte length")
    void stripsUtf8Bom(@NotNull @TempDir final Path temp) throws IOException {
        final Path file = temp.resolve("bom.txt");
        Files.write(file, new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 0x61});

        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parseFile(file);

        assertAll(
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("a"),
                () -> assertThat(result.unit().text().bomLength()).isEqualTo(3));
    }

    @Test
    @DisplayName("directory path returns an I/O diagnostic instead of throwing")
    void reportsDirectory(@NotNull @TempDir final Path temp) {
        final LanguageResult<SyntaxTree> result = LanguageTestSupport.language().parseFile(temp);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly(SourceCodes.CANNOT_READ.id()),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID));
    }

    @Test
    @DisplayName("non-default file-system path is rejected before loading")
    void rejectsForeignFileSystem(@NotNull @TempDir final Path temp) throws IOException {
        final Path archive = temp.resolve("sources.zip");
        final URI uri = URI.create("jar:" + archive.toUri());
        try (FileSystem fileSystem = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            final Path file = fileSystem.getPath("/tiny.txt");
            Files.writeString(file, "a", StandardCharsets.UTF_8);

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> LanguageTestSupport.language().parseFile(file))
                    .withMessageContaining("default file system");
        }
    }

    @Test
    @DisplayName("file parse rejects a null path")
    void rejectsNullFile() {
        assertThatNullPointerException()
                .isThrownBy(() -> LanguageTestSupport.language().parseFile(null))
                .withMessage("file");
    }
}
