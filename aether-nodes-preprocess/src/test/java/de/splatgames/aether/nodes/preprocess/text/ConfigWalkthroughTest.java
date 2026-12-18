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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the complete configuration-preprocessing walkthrough as one integration scenario.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigWalkthroughTest {

    @Test
    @DisplayName("walkthrough expands includes conditionals and one undefined value deterministically")
    void preprocessesConfigurationWalkthrough() {
        final String text = "@define PORT 8080\n"
                + "@include \"defaults.cfg\"\n"
                + "@if defined DEBUG\n"
                + "log = verbose\n"
                + "@else\n"
                + "log = ${LEVEL}\n"
                + "@endif\n"
                + "port = ${PORT}\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.cfg", text), ResourceId.parse("mem:/app.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of(
                        "/defaults.cfg", "@define HOST localhost")))
                .withBudget(Budget.defaults());
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@").withOpaqueRegion("/*", "*/"))
                .directive("define", TextDirectives.define())
                .directive("include", TextDirectives.include())
                .conditionals(
                        ConditionalKeywords.of("if", "elif", "else", "endif"),
                        ConditionEvaluators.definedAndBooleans())
                .substitution(SubstitutionSyntax.delimited("${", "}").withEscape("$${"))
                .build();

        final TextPreprocessResult result = processor.run(request);
        final Diagnostic diagnostic = diagnostics.snapshot().all().getFirst();

        assertAll(
                () -> assertThat(result.text().asString())
                        .isEqualTo("\n\n\n\n\nlog = ${LEVEL}\n\nport = 8080\n"),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).containsExactly("AN0448"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(root.span(86, 94)),
                () -> assertThat(result.report().inactiveRanges()).containsExactly(root.span(60, 74)),
                () -> assertThat(result.macros().names()).containsExactly("HOST", "PORT"),
                () -> assertThat(result.errorProof()).isNotNull());
    }
}
