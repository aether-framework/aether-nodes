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

import de.splatgames.aether.nodes.testkit.corpus.Corpus;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Runs the compact signature corpus through the JVM-signature kit facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Signature corpus")
class SignaturesCorpusTest {

    @TestFactory
    @DisplayName("each signature case matches its compact expected output")
    @NotNull
    Stream<DynamicNode> corpus() {
        // @start region="signatureCorpus"
        final Corpus corpus = Corpus.of(
                        Path.of("src/test/resources/examples/signatures-corpus/signatures.corpus"))
                .expected(SignaturesGoldenTest::renderKit)
                .errorPredicate(SignaturesGoldenTest::kitHasError);
        // @end
        // @start region="signatureCorpusTests"
        return AetherDynamicTests.corpus(corpus);
        // @end
    }
}
