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

package de.splatgames.aether.nodes.tree;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable tree-code metadata, templates and packaged explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeCodesTest {

    @Test
    @DisplayName("tree code declarations satisfy framework metadata rules")
    void declarationsSatisfyFrameworkRules() {
        assertThat(TreeCodes.values()).containsExactly(
                TreeCodes.ATTRIBUTE_CYCLE,
                TreeCodes.ATTRIBUTE_NOT_CONVERGED);

        for (final TreeCodes code : TreeCodes.values()) {
            final CodeRange range = CodeSpace.FRAMEWORK.rangeOf(code);
            assertAll(
                    () -> assertThat(code.toString()).isEqualTo(code.id()),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.defaultSeverity()).isSameAs(Severity.ERROR),
                    () -> assertThat(code.summary()).isNotBlank().hasSizeLessThanOrEqualTo(120),
                    () -> assertThat(Character.isLowerCase(code.summary().charAt(0))).isTrue(),
                    () -> assertThat(code.summary()).doesNotEndWith(".").doesNotContain("illegal"),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code.retired()).isFalse(),
                    () -> assertThat(CodeSpace.FRAMEWORK.accepts(code.id())).isTrue(),
                    () -> assertThat(range).isNotNull(),
                    () -> assertThat(range.category()).isEqualTo("syntax trees, tree utilities, attributes"));
        }
    }

    @Test
    @DisplayName("tree code templates retain their exact patterns and parameter order")
    void templatesRetainPatternsAndParameters() {
        assertAll(
                () -> assertThat(TreeCodes.ATTRIBUTE_CYCLE.template().pattern())
                        .isEqualTo("attribute {attribute} depends on itself: {chain}"),
                () -> assertThat(TreeCodes.ATTRIBUTE_CYCLE.template().parameterNames())
                        .isEqualTo(List.of("attribute", "chain")),
                () -> assertThat(TreeCodes.ATTRIBUTE_NOT_CONVERGED.template().pattern())
                        .isEqualTo("circular attribute {attribute} did not converge after {iterations} iterations"),
                () -> assertThat(TreeCodes.ATTRIBUTE_NOT_CONVERGED.template().parameterNames())
                        .isEqualTo(List.of("attribute", "iterations")));
    }

    @Test
    @DisplayName("the cycle explanation uses a holder rather than an illegal self-reference")
    void cycleExplanationUsesACompilableHolderPattern() {
        final String explanation = CodeSpace.FRAMEWORK.explanation(TreeCodes.ATTRIBUTE_CYCLE);

        assertAll(
                () -> assertThat(explanation).contains("final Attribute<Node, Integer>[] holder = new Attribute[1];"),
                () -> assertThat(explanation)
                        .contains("holder[0] = Attribute.of(\"depth\", current -> holder[0].get(current));"),
                () -> assertThat(explanation)
                        .doesNotContain("depth = Attribute.of(\"depth\", node -> depth.get(node))"));
    }

    @Test
    @DisplayName("tree code explanations are strict bounded UTF-8 Markdown resources")
    void explanationsAreWellFormedResources() throws IOException {
        for (final TreeCodes code : TreeCodes.values()) {
            final String expectedPrefix = "# " + code.id() + "\n\n";
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            final byte[] bytes = resourceBytes(code);

            assertAll(
                    () -> assertThat(explanation).isNotNull().startsWith(expectedPrefix),
                    () -> assertThat(bytes).hasSizeLessThan(65_536),
                    () -> assertThat(bytes.length < 3
                            || bytes[0] != (byte) 0xEF
                            || bytes[1] != (byte) 0xBB
                            || bytes[2] != (byte) 0xBF).isTrue(),
                    () -> assertThat(bytes).doesNotContain((byte) '\r'),
                    () -> assertThat(bytes[bytes.length - 1]).isEqualTo((byte) '\n'),
                    () -> assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(explanation));
        }
    }

    /**
     * Reads the raw class-path bytes for one explanation.
     *
     * @param code the code naming the resource
     * @return all resource bytes
     * @throws IOException if the packaged resource cannot be read
     * @throws AssertionError if the resource is absent
     */
    @NotNull
    private static byte[] resourceBytes(@NotNull final TreeCodes code) throws IOException {
        final String path = "/META-INF/aether-nodes/explain/AN/" + code.id() + ".md";
        try (InputStream input = TreeCodes.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new AssertionError("missing explanation resource " + path);
            }
            return input.readAllBytes();
        }
    }
}
