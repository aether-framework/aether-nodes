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
 * Verifies compiler SARIF decoding, URI handling and related-location bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifParserTest {

    /**
     * Representative compact SARIF log.
     */
    private static final String SARIF = """
            {"runs":[{
              "columnKind":"unicodeCodePoints",
              "results":[
                {"level":"error","ruleId":"5036","message":{"text":"undeclared identifier"},
                 "locations":[{"physicalLocation":{
                   "artifactLocation":{"uri":"file:///tmp/a%20b/q.c"},
                   "region":{"startLine":3,"startColumn":22,"endLine":3,"endColumn":25}
                 }}]},
                {"message":{"text":"default warning"}}
              ]
            }]}
            """.strip();

    @Test
    @DisplayName("decodes SARIF levels, primary ranges, column kinds and file URIs")
    void decodesSarifResults() {
        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(SARIF, null);

        assertThat(output.unparsedLines()).isZero();
        assertThat(output.diagnostics())
                .extracting(ToolDiagnostic::severity, ToolDiagnostic::message, ToolDiagnostic::option)
                .containsExactly(
                        tuple(ToolSeverity.ERROR, "undeclared identifier", null),
                        tuple(ToolSeverity.WARNING, "default warning", null));
        assertThat(output.diagnostics().get(0).location())
                .isEqualTo(new ToolLocation(
                        "/tmp/a b/q.c", 3, 22, 3, 25, ToolLocation.ColumnKind.CODE_POINT));
        assertThat(output.diagnostics().get(1).location()).isNull();
    }

    @Test
    @DisplayName("retains an end line even when SARIF omits the end column")
    void retainsEndLineWithoutEndColumn() {
        final String sarif = """
                {"runs":[{"results":[{"message":{"text":"multiline"},
                  "locations":[{"physicalLocation":{
                    "artifactLocation":{"uri":"q.c"},
                    "region":{"startLine":3,"endLine":5}
                  }}]}]}]}
                """;

        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(sarif, null);

        assertThat(output.diagnostics()).singleElement().satisfies(diagnostic ->
                assertThat(diagnostic.location()).isEqualTo(new ToolLocation(
                        "q.c", 3, 0, 5, 0, ToolLocation.ColumnKind.UNKNOWN)));
    }

    @Test
    @DisplayName("combines clang warning text, a SARIF log and a trailer")
    void combinesSarifWithTextOutput() {
        final String stderr = "clang-21: warning: diagnostic formatting in SARIF mode is currently unstable "
                + "[-Wsarif-format-unstable]\n\n" + SARIF + "\n\n1 error generated.\n";

        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(stderr, null);

        assertThat(output.unparsedLines()).isZero();
        assertThat(output.diagnostics())
                .extracting(ToolDiagnostic::message)
                .containsExactly(
                        "diagnostic formatting in SARIF mode is currently unstable",
                        "undeclared identifier",
                        "default warning");
        assertThat(output.diagnostics().get(0).option()).isEqualTo("-Wsarif-format-unstable");
    }

    @Test
    @DisplayName("decodes Windows file URIs and keeps malformed escapes verbatim")
    void decodesUriVariants() {
        final String sarif = """
                {"runs":[{"results":[
                  {"level":"note","message":{"text":"windows"},
                   "locations":[{"physicalLocation":{
                     "artifactLocation":{"uri":"file:///C:/x/q.c"},
                     "region":{"startLine":1}
                   }}]},
                  {"level":"none","message":{"text":"relative"},
                   "locations":[{"physicalLocation":{
                     "artifactLocation":{"uri":"src/a%ZZ.c"},
                     "region":{"startLine":2,"startColumn":1}
                   }}]}
                ]}]}
                """;

        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(sarif, null);

        assertThat(output.diagnostics())
                .extracting(diagnostic -> diagnostic.location() == null ? null : diagnostic.location().file())
                .containsExactly("C:/x/q.c", "src/a%ZZ.c");
        assertThat(output.diagnostics())
                .allMatch(diagnostic -> diagnostic.location().columnKind() == ToolLocation.ColumnKind.UNKNOWN);
    }

    @Test
    @DisplayName("ignores a file URI whose decoded path is empty")
    void ignoresEmptyFileUriPath() {
        final String sarif = """
                {"runs":[{"results":[{
                  "message":{"text":"empty path"},
                  "locations":[{"physicalLocation":{
                    "artifactLocation":{"uri":"file://host"},
                    "region":{"startLine":1}
                  }}]
                }]}]}
                """;

        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(sarif, null);

        assertThat(output.diagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.location()).isNull());
    }

    @Test
    @DisplayName("retains at most sixty-four related locations")
    void capsRelatedLocations() {
        final StringBuilder related = new StringBuilder();
        for (int index = 0; index < 65; index++) {
            if (index > 0) {
                related.append(',');
            }
            related.append("{\"message\":{\"text\":\"note ").append(index).append("\"}}");
        }
        final String sarif = "{\"runs\":[{\"results\":[{\"message\":{\"text\":\"root\"},"
                + "\"relatedLocations\":[" + related + "]}]}]}";

        final ParsedToolOutput output = DiagnosticParsers.sarif().parse(sarif, null);

        assertThat(output.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.children()).hasSize(64);
            assertThat(diagnostic.children().get(0).message()).isEqualTo("note 0");
            assertThat(diagnostic.children().get(63).message()).isEqualTo("note 63");
        });
    }

    @Test
    @DisplayName("decodes separate logs and counts each rejected result line once")
    void handlesSeparateAndRejectedLogs() {
        final ParsedToolOutput separate = DiagnosticParsers.sarif().parse("", SARIF);
        final ParsedToolOutput rejected = DiagnosticParsers.sarif().parse("{\"version\":\"2.1.0\"}", null);
        final ParsedToolOutput malformedResults = DiagnosticParsers.sarif().parse(
                "{\"runs\":[{\"results\":[1,2,3]}]}", null);

        assertThat(separate.diagnostics()).hasSize(2);
        assertThat(rejected.diagnostics()).isEmpty();
        assertThat(rejected.unparsedLines()).isEqualTo(1);
        assertThat(malformedResults.diagnostics()).isEmpty();
        assertThat(malformedResults.unparsedLines()).isEqualTo(1);
    }
}
