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

package de.splatgames.aether.nodes.examples.snippets.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies deterministic return values from all compiled analysis-host snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
final class HostSnippetsTest {

    @Test
    @DisplayName("analysis host snippets return their documented literal values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(
                        List.of("AN0200@TextRange[start=3, end=3]"), HostSnippets.ideHostQuickStart()),
                () -> assertEquals(List.of(3L, "a + c"), HostSnippets.workspaceChangeEdits()),
                () -> assertEquals(List.of(3L, "b"), HostSnippets.diskChange()),
                () -> assertEquals(6, HostSnippets.languageFeaturesRelex()),
                () -> assertEquals(List.of("a.tar.gz", "gz"), HostSnippets.vfsPathParts()),
                () -> assertEquals("content modified", HostSnippets.analysisCancellation()),
                () -> assertEquals("beta in names.tiny", HostSnippets.analysisInFile()));
    }

    @Test
    @DisplayName("diagnostics snippet runs its registered provider")
    void diagnosticsSnippetRunsProvider() {
        assertTrue(HostSnippets.languageFeaturesDiagnostics());
    }
}
