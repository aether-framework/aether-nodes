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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSON error validation, diagnostic spans, and bounded string form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonErrorTest {

    @Test
    @DisplayName("diagnostic spans a surrogate pair and uses an empty span at input end")
    void createsUtf16AwareDiagnosticSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("x.json", "a😀"));
        final JsonError pairError = unexpected(1);
        final JsonError endError = unexpected(3);
        final Diagnostic pair = pairError.toDiagnostic(unit);
        final Diagnostic end = endError.toDiagnostic(unit);
        assertAll(
                () -> assertThat(pair.labels().getFirst().span().start()).isEqualTo(1),
                () -> assertThat(pair.labels().getFirst().span().end()).isEqualTo(3),
                () -> assertThat(end.labels().getFirst().span().start()).isEqualTo(3),
                () -> assertThat(end.labels().getFirst().span().end()).isEqualTo(3),
                () -> assertThat(pair.severity()).isEqualTo(JsonCodes.UNEXPECTED_CHARACTER.defaultSeverity()));
    }

    @Test
    @DisplayName("record validation and source bounds reject invalid arguments")
    void rejectsInvalidArguments() {
        final JsonError error = unexpected(2);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("x.json", "x"));
        assertThatIllegalArgumentException().isThrownBy(() -> error.toDiagnostic(unit));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new JsonError(JsonCodes.TRAILING_CONTENT, -1,
                        JsonCodes.TRAILING_CONTENT.template().bind()));
        assertThatNullPointerException().isThrownBy(() -> new JsonError(null, 0,
                JsonCodes.TRAILING_CONTENT.template().bind()));
        assertThatNullPointerException().isThrownBy(() -> new JsonError(JsonCodes.TRAILING_CONTENT, 0, null));
        assertThatNullPointerException().isThrownBy(() -> error.toDiagnostic(null));
    }

    @Test
    @DisplayName("toString includes the stable code, offset, and plain structured message")
    void rendersDescription() {
        assertThat(unexpected(0).toString())
                .isEqualTo("AN0920 at 0: unexpected character `x` in JSON, expected a value");
    }

    /**
     * Creates a fixed unexpected-character error for span tests.
     *
     * @param offset error offset
     * @return structured JSON error
     */
    @NotNull
    private static JsonError unexpected(final int offset) {
        return new JsonError(
                JsonCodes.UNEXPECTED_CHARACTER,
                offset,
                JsonCodes.UNEXPECTED_CHARACTER.template().bind(
                        Arg.code("character", "x"),
                        Arg.text("expected", "a value")));
    }
}
