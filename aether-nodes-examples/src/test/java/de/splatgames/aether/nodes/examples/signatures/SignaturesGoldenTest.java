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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Runs one signature corpus through the hand-written parser, combinator grammar and embedder facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturesGoldenTest {

    @TestFactory
    @DisplayName("signature corpus matches all three implementations and every prefix is total")
    @NotNull
    Stream<DynamicNode> golden() {
        // @start region="signatureGoldenDirectory"
        // The kit classifies files; trailing-comma.sig deliberately records a combinator error under ok.
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/signatures"), ".sig")
                .snapshot("hand", input -> renderParse(SigParser.tryParse(input)))
                .snapshot("combinator", input -> renderParse(SigGrammar.tryParse(input)))
                .snapshot("kit", SignaturesGoldenTest::renderKit)
                .check((name, input) -> parseEveryPrefix(input))
                .errorPredicate(SignaturesGoldenTest::kitHasError);
        // @end
        // @start region="signatureGoldenTests"
        return AetherDynamicTests.golden(directory);
        // @end
    }

    /**
     * Formats one toy-parser result with literal status, value, codes, ranges and messages.
     *
     * @param result parse result to snapshot
     * @return stable line-oriented snapshot text
     */
    @NotNull
    private static String renderParse(@NotNull final ParseResult<MethodSig> result) {
        final StringBuilder output = new StringBuilder();
        output.append("status: ").append(result.status()).append('\n');
        output.append("value: ").append(result.value()).append('\n');
        for (final Diagnostic diagnostic : result.diagnostics()) {
            output.append(Objects.requireNonNull(diagnostic.code(), "diagnostic code").id())
                    .append(' ')
                    .append(diagnostic.anchorSpan().start())
                    .append("..")
                    .append(diagnostic.anchorSpan().end())
                    .append(' ')
                    .append(diagnostic.message().toPlainString())
                    .append('\n');
        }
        return output.toString();
    }

    /**
     * Formats the kit facade as descriptor and Java-like text or its rendered diagnostics.
     *
     * @param input complete corpus input
     * @return stable embedder output
     */
    @NotNull
    static String renderKit(@NotNull final String input) {
        final StringBuilder errors = new StringBuilder();
        try {
            @Nullable final MethodTypeDesc descriptor = HandlerSignatures.parseHandler(input, errors);
            if (descriptor == null) {
                return errors.toString();
            }
            return "descriptor: " + descriptor.descriptorString() + "\njavaLike: "
                    + HandlerSignatures.describe(descriptor) + "\n";
        } catch (final IOException impossible) {
            throw new AssertionError("StringBuilder rejected diagnostic text", impossible);
        }
    }

    /**
     * Parses every UTF-16 prefix with all three implementations to pin total malformed-input handling.
     *
     * @param input complete corpus input
     */
    private static void parseEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            final String prefix = input.substring(0, end);
            SigParser.tryParse(prefix).status();
            SigGrammar.tryParse(prefix).status();
            renderKit(prefix);
        }
    }

    /**
     * Classifies corpus files by the embedder facade's resolved result.
     *
     * @param input complete corpus input
     * @return whether the kit rejects the input
     */
    static boolean kitHasError(@NotNull final String input) {
        final StringBuilder errors = new StringBuilder();
        try {
            return HandlerSignatures.parseHandler(input, errors) == null;
        } catch (final IOException impossible) {
            throw new AssertionError("StringBuilder rejected diagnostic text", impossible);
        }
    }
}
