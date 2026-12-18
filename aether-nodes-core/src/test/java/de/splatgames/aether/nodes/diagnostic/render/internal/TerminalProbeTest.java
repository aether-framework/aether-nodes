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

import de.splatgames.aether.nodes.diagnostic.render.GlyphSet;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic terminal policy with injected process state.
 *
 * <p>A real-terminal branch can be checked manually with {@code script -q -c 'java ...' /dev/null}; automated tests
 * deliberately make no assertion about the build runner's console.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TerminalProbeTest {

    @Test
    @DisplayName("automatic colour follows terminal NO_COLOR and TERM rules")
    void appliesColorPolicy() {
        assertAll(
                () -> assertThat(TerminalProbe.colorAllowed(Map.of(), true)).isTrue(),
                () -> assertThat(TerminalProbe.colorAllowed(Map.of("NO_COLOR", ""), true)).isTrue(),
                () -> assertThat(TerminalProbe.colorAllowed(Map.of("NO_COLOR", "1"), true)).isFalse(),
                () -> assertThat(TerminalProbe.colorAllowed(Map.of("TERM", "dumb"), true)).isFalse(),
                () -> assertThat(TerminalProbe.colorAllowed(Map.of("TERM", "DUMB"), true)).isTrue(),
                () -> assertThat(TerminalProbe.colorAllowed(Map.of(), false)).isFalse());
    }

    @Test
    @DisplayName("glyph probing requires every Unicode renderer glyph to be encodable")
    void selectsEncodableGlyphSet() {
        assertAll(
                () -> assertThat(TerminalProbe.glyphsFor("US-ASCII")).isEqualTo(GlyphSet.ASCII),
                () -> assertThat(TerminalProbe.glyphsFor("ISO-8859-1")).isEqualTo(GlyphSet.ASCII),
                () -> assertThat(TerminalProbe.glyphsFor("UTF-8")).isEqualTo(GlyphSet.UNICODE),
                () -> assertThat(TerminalProbe.glyphsFor(null)).isEqualTo(GlyphSet.ASCII),
                () -> assertThat(TerminalProbe.glyphsFor("no-such-charset")).isEqualTo(GlyphSet.ASCII));
    }

    @Test
    @DisplayName("terminal columns accept only plain decimal values from 40 through 1000")
    void parsesTerminalColumns() {
        assertAll(
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "80"), 100)).isEqualTo(80),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "40"), 100)).isEqualTo(40),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "1000"), 100)).isEqualTo(1000),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "10"), 100)).isEqualTo(100),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "2000"), 100)).isEqualTo(100),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "abc"), 100)).isEqualTo(100),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", ""), 100)).isEqualTo(100),
                () -> assertThat(TerminalProbe.columns(Map.of("COLUMNS", "+80"), 100)).isEqualTo(100),
                () -> assertThat(TerminalProbe.columns(Map.of(), 100)).isEqualTo(100));
    }

    @Test
    @DisplayName("process-backed terminal probes do not throw")
    void probesProcessWithoutThrowing() {
        assertAll(
                () -> assertThatCode(TerminalProbe::isTerminal).doesNotThrowAnyException(),
                () -> assertThat(TerminalProbe.stderrCharsetName()).isNotEmpty(),
                () -> assertThat(TerminalProbe.environment()).doesNotContainKey(null),
                () -> assertThat(TerminalProbe.UNICODE_GLYPHS).isEqualTo("│╭▸├━─╰╴┏┃┗…␀␡◌"));
    }
}
