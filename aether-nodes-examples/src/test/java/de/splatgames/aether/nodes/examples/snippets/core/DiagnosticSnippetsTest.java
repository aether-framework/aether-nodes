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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the exact results documented by the compiled diagnostic snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticSnippetsTest {

    @Test
    @DisplayName("reportError builds the documented diagnostic")
    void reportErrorBuildsDocumentedDiagnostic() {
        assertEquals("error \"expected a number\" @#0:7..9 (1 note)",
                DiagnosticSnippets.reportError());
    }

    @Test
    @DisplayName("messageTemplate renders typed arguments")
    void messageTemplateRendersTypedArguments() {
        assertEquals("expected `integer`, found 80:tcp", DiagnosticSnippets.messageTemplate());
    }

    @Test
    @DisplayName("messageTemplateFill renders the same typed arguments")
    void messageTemplateFillRendersTypedArguments() {
        assertEquals("expected `integer`, found 80:tcp", DiagnosticSnippets.messageTemplateFill());
    }

    @Test
    @DisplayName("declareLint registers the warning lint with its default level")
    void declareLintRegistersWarningDefault() {
        final DiagnosticCode code = DiagnosticSnippets.declareLint();
        assertEquals("LC0001", code.id());
        assertEquals(LintLevel.WARN, code.lint().defaultLevel());
    }

    @Test
    @DisplayName("codeDeclaration delegates metadata and binds its template")
    void codeDeclarationBindsTemplate() {
        assertEquals("DC0002: value `?` is invalid", DiagnosticSnippets.codeDeclaration());
    }

    @Test
    @DisplayName("codeEnum initializes its code space after its constants")
    void codeEnumInitializesCodeSpaceAfterConstants() {
        assertEquals("MC2004 shadowed-key Mini Config", DiagnosticSnippets.codeEnum());
    }

    @Test
    @DisplayName("codeRegistry resolves folded ids and lint groups")
    void codeRegistryResolvesFoldedIdsAndLintGroups() {
        assertEquals("MC2004 [MC3001]", DiagnosticSnippets.codeRegistry());
    }

    @Test
    @DisplayName("explainCode reads the committed explanation")
    void explainCodeReadsCommittedExplanation() {
        assertEquals("# MC2004", DiagnosticSnippets.explainCode());
    }

    @Test
    @DisplayName("suggestFix attaches the documented replacement")
    void suggestFixAttachesDocumentedReplacement() {
        assertEquals("error \"invalid port\" @#0:7..9 (1 suggestion)",
                DiagnosticSnippets.suggestFix());
    }

    @Test
    @DisplayName("didYouMean chooses and ranks deterministically")
    void didYouMeanChoosesAndRanksDeterministically() {
        assertEquals("port [port]", DiagnosticSnippets.didYouMean());
    }

    @Test
    @DisplayName("failFast reports the documented source location")
    void failFastReportsDocumentedSourceLocation() {
        assertEquals("config.mc:1:8: error: invalid port", DiagnosticSnippets.failFast());
    }
}
