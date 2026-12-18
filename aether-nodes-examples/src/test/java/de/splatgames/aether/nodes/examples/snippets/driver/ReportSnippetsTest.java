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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.report.ExplainCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every compiled machine-readable reporting example and its fallback branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportSnippetsTest {

    @Test
    @DisplayName("jsonLinesWriter returns one diagnostic and one exact summary record")
    void writesJsonLinesStream() {
        final String location = "{\"path\":\"main.calc\",\"unit\":0,\"start\":2,\"end\":3,"
                + "\"line\":1,\"column\":3,\"endLine\":1,\"endColumn\":4}";
        final String expected = "{\"type\":\"diagnostic\",\"version\":1,\"severity\":\"error\","
                + "\"message\":\"expected an operand\",\"location\":" + location
                + ",\"labels\":[{\"style\":\"primary\",\"message\":null,\"location\":"
                + location + "}]}\n"
                + "{\"type\":\"summary\",\"version\":1,\"errors\":1,\"warnings\":0,"
                + "\"infos\":0,\"hints\":0,\"bugs\":0,\"hidden\":0,\"suppressed\":0,\"codes\":[]}\n";

        assertEquals(expected, ReportSnippets.jsonLinesWriter());
    }

    @Test
    @DisplayName("readDiagnostics restores the original message exactly")
    void readsDiagnosticStream() {
        assertEquals("1:true:expected an operand", ReportSnippets.readDiagnostics());
    }

    @Test
    @DisplayName("sarifLog returns one compact SARIF run with a located result")
    void writesSarifLog() {
        final String expected = "{\"$schema\":\"https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/"
                + "os/schemas/sarif-schema-2.1.0.json\",\"version\":\"2.1.0\",\"runs\":[{\"tool\":{"
                + "\"driver\":{\"name\":\"example-compiler\",\"version\":\"1.0\",\"informationUri\":"
                + "\"https://example.test/compiler\",\"rules\":[]}},\"invocations\":[{\"executionSuccessful\":"
                + "true}],\"columnKind\":\"utf16CodeUnits\",\"results\":[{\"level\":\"error\",\"message\":{"
                + "\"text\":\"expected an operand\"},\"locations\":[{\"id\":0,\"physicalLocation\":{"
                + "\"artifactLocation\":{\"uri\":\"main.calc\"},\"region\":{\"startLine\":1,\"startColumn\":3,"
                + "\"endLine\":1,\"endColumn\":4,\"charOffset\":2,\"charLength\":1,\"snippet\":{\"text\":"
                + "\"+\"}}},\"properties\":{\"aetherVirtual\":true}}],\"properties\":{\"aetherSeverity\":"
                + "\"error\"}}],\"properties\":{\"aetherNodesSchema\":1}}]}\n";

        assertEquals(expected, ReportSnippets.sarifLog());
    }

    @Test
    @DisplayName("explainCode returns the packaged AN0203 Markdown")
    void explainsKnownCode() throws Exception {
        assertEquals(
                "# AN0203\n\n"
                        + "The grammar completed its root before all significant input was consumed. Complete the "
                        + "entry rule so it accepts the intended suffix, or use `ParseOptions.withPartialInput(true)` "
                        + "when the operation deliberately parses a fragment.\n",
                ReportSnippets.explainCode());
    }

    @Test
    @DisplayName("unknown explain branch writes nothing and reports its literal diagnostic")
    void rejectsUnknownCodeWithoutOutput() throws Exception {
        final Diagnostics diagnostics = Diagnostics.builder().build();
        final StringBuilder out = new StringBuilder();

        final int exit = ExplainCommand.run("XX9999", CodeRegistry.empty(), out, diagnostics);
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertEquals(2, exit),
                () -> assertEquals("", out.toString()),
                () -> assertEquals(
                        "AN0891", Objects.requireNonNull(reported.all().getFirst().code()).id()),
                () -> assertEquals(
                        "unknown diagnostic code `XX9999`",
                        reported.all().getFirst().message().toPlainString()));
    }

    @Test
    @DisplayName("buildEvents returns fixed artifact, unit, timing, and successful exit records")
    void writesBuildEvents() {
        assertEquals(
                "{\"type\":\"artifact\",\"version\":1,\"path\":\"classes/Main.class\","
                        + "\"unit\":\"src:Main.calc\",\"kind\":\"class\"}\n"
                        + "{\"type\":\"unit\",\"version\":1,\"unit\":\"src:Main.calc\","
                        + "\"status\":\"compiled\",\"reasons\":[\"no-entry\"]}\n"
                        + "{\"type\":\"timing\",\"version\":1,\"phase\":\"compile\","
                        + "\"nanos\":25000}\n"
                        + "{\"type\":\"exit\",\"version\":1,\"code\":0,\"status\":\"success\"}\n",
                ReportSnippets.buildEvents());
    }
}
