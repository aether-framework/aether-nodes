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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.StringWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every hand-written SARIF structure check with an intentionally broken log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SarifStructureTest {

    /**
     * Required schema URI.
     */
    @NotNull
    private static final String SCHEMA =
            "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json";

    @Test
    @DisplayName("writer empty log passes the checker and malformed roots fail")
    void acceptsWriterOutputAndRejectsMalformedRoots() {
        final String valid = emptyLog();

        assertAll(
                () -> assertThat(SarifStructure.errors(valid)).isEmpty(),
                () -> SarifStructure.assertValid(valid),
                () -> assertThat(SarifStructure.errors("{")).containsExactly("$: invalid JSON"),
                () -> assertThat(SarifStructure.errors("[]")).containsExactly("$: object required"),
                () -> assertThatThrownBy(() -> SarifStructure.assertValid("[]"))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining("object required"));
    }

    @Test
    @DisplayName("fixed schema version column kind and required run properties are checked")
    void rejectsBrokenRunEnvelope() {
        final String valid = emptyLog();
        final String wrongSchema = valid.replace(SCHEMA, "https://example.test/wrong.json");
        final String wrongVersion = valid.replace("\"version\":\"2.1.0\"", "\"version\":\"2.0.0\"");
        final String wrongColumns = valid.replace("utf16CodeUnits", "bytes");
        final String missingName = valid.replace("\"name\":\"tool\"", "\"name\":7");
        final String missingSuccess = valid.replace(
                "\"executionSuccessful\":true", "\"executionSuccessful\":\"yes\"");

        assertAll(
                () -> assertThat(SarifStructure.errors(wrongSchema).toString()).contains("expected " + SCHEMA),
                () -> assertThat(SarifStructure.errors(wrongVersion).toString()).contains("expected 2.1.0"),
                () -> assertThat(SarifStructure.errors(wrongColumns).toString()).contains("unknown column kind"),
                () -> assertThat(SarifStructure.errors(missingName).toString()).contains("string required"),
                () -> assertThat(SarifStructure.errors(missingSuccess).toString())
                        .contains("boolean required"));
    }

    @Test
    @DisplayName("levels rule indices extension references and descriptor ids are checked")
    void rejectsBrokenRulesAndReferences() {
        final String valid = logWithResult(
                "{\"ruleId\":\"MC0001\",\"ruleIndex\":0,\"level\":\"error\","
                        + "\"message\":{\"text\":\"m\"}}");
        final String badLevel = valid.replace("\"level\":\"error\"", "\"level\":\"loud\"");
        final String badDriverIndex = valid.replace("\"ruleIndex\":0", "\"ruleIndex\":1");
        final String badRuleId = valid.replace("{\"id\":\"MC0001\"}", "{\"name\":\"missing-id\"}");
        final String external = logWithResult(
                "{\"ruleId\":\"AN0001\",\"rule\":{\"id\":\"AN0001\",\"index\":1,"
                        + "\"toolComponent\":{\"index\":0}},\"level\":\"error\","
                        + "\"message\":{\"text\":\"m\"}}");
        final String missingExtension = external.replace(
                ",\"extensions\":[{\"name\":\"ext\",\"rules\":[{\"id\":\"AN0001\"}]}]", "");

        assertAll(
                () -> assertThat(SarifStructure.errors(valid)).isEmpty(),
                () -> assertThat(SarifStructure.errors(badLevel).toString()).contains("unknown level"),
                () -> assertThat(SarifStructure.errors(badDriverIndex).toString())
                        .contains("out of driver rule range"),
                () -> assertThat(SarifStructure.errors(badRuleId).toString()).contains("string required"),
                () -> assertThat(SarifStructure.errors(external).toString())
                        .contains("out of extension rule range"),
                () -> assertThat(SarifStructure.errors(missingExtension).toString())
                        .contains("extension zero required"));
    }

    @Test
    @DisplayName("location ids relationship targets messages stacks and fixes are checked")
    void rejectsBrokenNestedStructures() {
        final String validResult = "{\"level\":\"note\",\"message\":{\"text\":\"m\"},"
                + "\"locations\":[{\"id\":0,\"relationships\":[{\"target\":1}]}],"
                + "\"relatedLocations\":[{\"id\":1}],"
                + "\"stacks\":[{\"frames\":[]}],\"fixes\":[{\"artifactChanges\":[{"
                + "\"artifactLocation\":{},\"replacements\":[{\"deletedRegion\":{}}]}]}]}";
        final String valid = logWithResult(validResult);
        final String duplicate = valid.replace("\"relatedLocations\":[{\"id\":1}]",
                "\"relatedLocations\":[{\"id\":0}]");
        final String unknownTarget = valid.replace("\"target\":1", "\"target\":99");
        final String missingMessageText = valid.replace("\"message\":{\"text\":\"m\"}",
                "\"message\":{}");
        final String missingFrames = valid.replace("\"stacks\":[{\"frames\":[]}]", "\"stacks\":[{}]");
        final String missingChanges = valid.replace(
                "\"artifactChanges\":[{\"artifactLocation\":{},\"replacements\":[{"
                        + "\"deletedRegion\":{}}]}]",
                "\"artifactChanges\":null");
        final String missingDeleted = valid.replace("{\"deletedRegion\":{}}", "{}");
        final String brokenNotification = valid.replace(
                "\"invocations\":[{\"executionSuccessful\":true}]",
                "\"invocations\":[{\"executionSuccessful\":false,"
                        + "\"toolExecutionNotifications\":[{}]}]");

        assertAll(
                () -> assertThat(SarifStructure.errors(valid)).isEmpty(),
                () -> assertThat(SarifStructure.errors(duplicate).toString())
                        .contains("related id must be at least one", "duplicate location id"),
                () -> assertThat(SarifStructure.errors(unknownTarget).toString())
                        .contains("unknown location id"),
                () -> assertThat(SarifStructure.errors(missingMessageText).toString())
                        .contains("text: string required"),
                () -> assertThat(SarifStructure.errors(missingFrames).toString())
                        .contains("frames: array required"),
                () -> assertThat(SarifStructure.errors(missingChanges).toString())
                        .contains("artifactChanges: array required"),
                () -> assertThat(SarifStructure.errors(missingDeleted).toString())
                        .contains("deletedRegion: object required"),
                () -> assertThat(SarifStructure.errors(brokenNotification).toString())
                        .contains("message: object required"));
    }

    /**
     * Writes the production empty compact log used as the valid baseline.
     *
     * @return valid SARIF text
     */
    @NotNull
    private static String emptyLog() {
        final StringWriter out = new StringWriter();
        final SarifOptions options = SarifOptions.builder().prettyPrint(false).fingerprints(false).build();
        SarifLogWriter.create(
                out, SourceMap.create(), new ToolDescriptor("tool", null, null), options).close();
        return out.toString();
    }

    /**
     * Wraps one result with one driver rule and one extension rule.
     *
     * @param result result JSON object
     * @return complete compact SARIF log
     */
    @NotNull
    private static String logWithResult(@NotNull final String result) {
        return "{\"$schema\":\"" + SCHEMA + "\",\"version\":\"2.1.0\",\"runs\":[{"
                + "\"tool\":{\"driver\":{\"name\":\"tool\",\"rules\":[{\"id\":\"MC0001\"}]},"
                + "\"extensions\":[{\"name\":\"ext\",\"rules\":[{\"id\":\"AN0001\"}]}]},"
                + "\"invocations\":[{\"executionSuccessful\":true}],"
                + "\"columnKind\":\"utf16CodeUnits\",\"results\":[" + result + "]}]}";
    }
}
