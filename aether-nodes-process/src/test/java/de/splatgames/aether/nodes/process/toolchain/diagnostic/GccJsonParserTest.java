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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies GCC JSON decoding when arrays are embedded among ordinary stderr lines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GccJsonParserTest {

    /**
     * Representative GCC JSON array with a range, option and child note.
     */
    private static final String JSON = """
            [
              {"kind":"warning","message":"conversion warning","option":"-Wconversion",
               "locations":[{
                 "caret":{"file":"k1","line":12,"byte-column":11,"column":11},
                 "finish":{"file":"k1","line":12,"byte-column":13}
               }],
               "children":[{"kind":"note","message":"declared here","locations":[]}]},
              {"kind":"error","message":"missing name","locations":[]}
            ]
            """.strip();

    @Test
    @DisplayName("decodes GCC severities, byte ranges, options and children")
    void decodesGccArray() {
        final ParsedToolOutput output = DiagnosticParsers.gccJson().parse(JSON, null);

        assertThat(output.unparsedLines()).isZero();
        assertThat(output.diagnostics())
                .extracting(ToolDiagnostic::severity, ToolDiagnostic::message, ToolDiagnostic::option)
                .containsExactly(
                        tuple(ToolSeverity.WARNING, "conversion warning", "-Wconversion"),
                        tuple(ToolSeverity.ERROR, "missing name", null));
        assertThat(output.diagnostics().get(0).location())
                .isEqualTo(new ToolLocation("k1", 12, 11, 12, 14, ToolLocation.ColumnKind.BYTE));
        assertThat(output.diagnostics().get(0).children())
                .extracting(ToolDiagnostic::message)
                .containsExactly("declared here");
        assertThat(output.diagnostics().get(1).location()).isNull();
    }

    @Test
    @DisplayName("combines embedded arrays and ordinary linker text")
    void combinesStructuredAndTextOutput() {
        final String mixed = JSON + "\n[]\n/obj/a.o:(.text+0x1): undefined reference to `missing'\n"
                + "collect2: error: ld returned 1 exit status\n";

        final ParsedToolOutput output = DiagnosticParsers.gccJson().parse(mixed, null);

        assertThat(output.unparsedLines()).isZero();
        assertThat(output.diagnostics())
                .extracting(ToolDiagnostic::message)
                .containsExactly(
                        "conversion warning",
                        "missing name",
                        "undefined reference to `missing'",
                        "ld returned 1 exit status");
    }

    @Test
    @DisplayName("counts each rejected structured output line once and falls back from malformed JSON to text rules")
    void countsMalformedStructuredEntries() {
        final String malformed = """
                [{"kind":"unknown","message":"x"},3,{"kind":"error"}]
                [parse exception: expected list (at 1:0)]
                [{"kind":"error","message":"truncated"
                """;

        final ParsedToolOutput output = DiagnosticParsers.gccJson().parse(malformed, null);

        assertThat(output.diagnostics()).isEmpty();
        assertThat(output.unparsedLines()).isEqualTo(3);
        assertThat(DiagnosticParsers.gccJson().parse("[1,2,3]", null).unparsedLines()).isEqualTo(1);
    }

    @Test
    @DisplayName("decodes a separately captured GCC array after stderr")
    void decodesSeparateStructuredOutput() {
        final ParsedToolOutput output = DiagnosticParsers.gccJson().parse(
                "driver: warning: plain warning\n",
                JSON);

        assertThat(output.diagnostics())
                .extracting(ToolDiagnostic::message)
                .containsExactly("plain warning", "conversion warning", "missing name");
        assertThat(output.unparsedLines()).isZero();
    }

    @Test
    @DisplayName("drops descendants below the depth cap without throwing")
    void dropsOverDeepChildren() {
        final StringBuilder json = new StringBuilder();
        for (int depth = 0; depth < 40; depth++) {
            json.append("{\"kind\":\"note\",\"message\":\"n\",\"children\":[");
        }
        json.append("{\"kind\":\"note\",\"message\":\"leaf\"}");
        for (int depth = 0; depth < 40; depth++) {
            json.append("]}");
        }

        final ParsedToolOutput output = DiagnosticParsers.gccJson().parse("[" + json + "]", null);

        assertThat(output.diagnostics()).hasSize(1);
        ToolDiagnostic diagnostic = output.diagnostics().get(0);
        int depth = 1;
        while (!diagnostic.children().isEmpty()) {
            diagnostic = diagnostic.children().get(0);
            depth++;
        }
        assertThat(depth).isEqualTo(ToolDiagnostic.MAX_DEPTH);
    }
}
