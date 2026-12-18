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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies exact results documented by the compiled source-report snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceReportSnippetsTest {

    @Test
    @DisplayName("reportLoadFailure converts a missing file into a plain loading headline")
    void reportLoadFailureConvertsMissingFile(@NotNull @TempDir final Path directory) {
        final List<String> headlines = SourceReportSnippets.reportLoadFailure(directory.resolve("missing.cfg"));

        assertEquals(1, headlines.size());
        assertTrue(headlines.getFirst().startsWith("cannot read "));
    }

    @Test
    @DisplayName("reportLookupFailure converts deny-all policy refusal to AN0021 wording")
    void reportLookupFailureConvertsDeniedRequest() {
        final List<String> headlines = SourceReportSnippets.reportLookupFailure(
                ResourceResolvers.denyAll(), "config/app.cfg");

        assertEquals(List.of(
                "access to config/app.cfg is denied: resource access is not permitted"), headlines);
    }

    @Test
    @DisplayName("explainSourceCode returns the packaged explanation heading")
    void explainSourceCodeReturnsHeading() {
        assertEquals("# AN0001", SourceReportSnippets.explainSourceCode());
    }
}
