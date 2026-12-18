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

package de.splatgames.aether.nodes.diagnostic.render.internal;

import de.splatgames.aether.nodes.diagnostic.render.Palette;
import de.splatgames.aether.nodes.diagnostic.render.StyleRole;
import java.net.URI;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact SGR and OSC bytes and palette validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnsiWriterTest {

    @Test
    @DisplayName("disabled colour and empty palette entries append unstyled text")
    void appendsUnstyledText() {
        final StringBuilder disabled = new StringBuilder();
        final AnsiWriter disabledWriter = new AnsiWriter(disabled, Palette.standard(), false, false);
        disabledWriter.styled(StyleRole.ERROR, "error");

        final StringBuilder plain = new StringBuilder();
        final AnsiWriter plainWriter = new AnsiWriter(plain, Palette.plain(), true, false);
        plainWriter.styled(StyleRole.ERROR, "error");

        assertAll(
                () -> assertThat(disabled).hasToString("error"),
                () -> assertThat(plain).hasToString("error"));
    }

    @Test
    @DisplayName("colour wraps non-empty text in exact SGR and reset sequences")
    void wrapsSgrExactly() {
        final StringBuilder out = new StringBuilder();
        final AnsiWriter writer = new AnsiWriter(out, Palette.standard(), true, false);

        writer.styled(StyleRole.ERROR, "error");
        writer.styled(StyleRole.ERROR, "");

        assertThat(out).hasToString("\u001B[1;31merror\u001B[0m");
    }

    @Test
    @DisplayName("primary underline falls back to the severity role")
    void appliesPrimaryFallback() {
        final StringBuilder out = new StringBuilder();
        final AnsiWriter writer = new AnsiWriter(out, Palette.standard(), true, false);

        writer.styled(StyleRole.PRIMARY_UNDERLINE, StyleRole.WARNING, "^");

        assertThat(out).hasToString("\u001B[1;33m^\u001B[0m");
    }

    @Test
    @DisplayName("portable links wrap styled text in exact OSC 8 sequences")
    void writesPortableLink() {
        final StringBuilder out = new StringBuilder();
        final AnsiWriter writer = new AnsiWriter(out, Palette.plain(), true, true);

        writer.link(URI.create("https://example.test/E1000"), StyleRole.ERROR, "E1000");

        assertThat(out).hasToString("\u001B]8;;https://example.test/E1000\u001B\\E1000\u001B]8;;\u001B\\");
    }

    @Test
    @DisplayName("non-ASCII and disabled link targets degrade to ordinary styling")
    void skipsNonPortableLink() {
        final StringBuilder nonAscii = new StringBuilder();
        final AnsiWriter nonAsciiWriter = new AnsiWriter(nonAscii, Palette.plain(), true, true);
        nonAsciiWriter.link(URI.create("https://example.test/é"), StyleRole.ERROR, "E1000");

        final StringBuilder disabled = new StringBuilder();
        final AnsiWriter disabledWriter = new AnsiWriter(disabled, Palette.plain(), true, false);
        disabledWriter.link(URI.create("https://example.test/E1000"), StyleRole.ERROR, "E1000");

        assertAll(
                () -> assertThat(nonAscii).hasToString("E1000"),
                () -> assertThat(disabled).hasToString("E1000"));
    }

    @Test
    @DisplayName("palette null and invalid SGR values are rejected before terminal control is emitted")
    void validatesPaletteOutput() {
        final AnsiWriter nullWriter = new AnsiWriter(new StringBuilder(), role -> null, true, false);
        final AnsiWriter invalidWriter = new AnsiWriter(new StringBuilder(), role -> "31m", true, false);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> nullWriter.styled(StyleRole.ERROR, "x"))
                        .withMessage("palette returned null for ERROR"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> invalidWriter.styled(StyleRole.ERROR, "x"))
                        .withMessage("palette returned invalid SGR for ERROR: 31m"));
    }

}
