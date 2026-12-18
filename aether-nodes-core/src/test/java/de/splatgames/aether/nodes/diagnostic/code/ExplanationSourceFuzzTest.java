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

package de.splatgames.aether.nodes.diagnostic.code;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes strict UTF-8 decoding and explanation paths against round-trip and containment invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExplanationSourceFuzzTest {

    /**
     * Fixed explanation-tree prefix without its following separator.
     */
    @NotNull
    private static final String ROOT = "META-INF/aether-nodes/explain";

    /**
     * Numeric space used to exercise path construction.
     */
    @NotNull
    private static final CodeSpace NUMERIC = CodeSpace.numeric("ZZ").build();

    /**
     * Identifier space used to exercise path construction.
     */
    @NotNull
    private static final CodeSpace IDENTIFIER = CodeSpace.identifier("zz-kit").build();

    @FuzzTest
    @DisplayName("strict decoding either rejects bytes or round trips them exactly")
    void decodesOrRejects(@NotNull final FuzzedDataProvider data) {
        final byte[] bytes = data.consumeRemainingAsBytes();
        final String decoded;
        try {
            decoded = ClasspathExplanations.decode(bytes, "fuzz");
        } catch (final IllegalStateException expected) {
            return;
        }

        final ByteBuffer encodedBuffer;
        try {
            encodedBuffer = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(decoded));
        } catch (final CharacterCodingException exception) {
            throw new AssertionError("successfully decoded text did not encode as strict UTF-8", exception);
        }
        final byte[] encoded = new byte[encodedBuffer.remaining()];
        encodedBuffer.get(encoded);
        if (!Arrays.equals(bytes, encoded)) {
            throw new AssertionError("strict UTF-8 decoding did not round trip the original bytes");
        }
    }

    @FuzzTest
    @DisplayName("accepted code ids always stay within the explanation tree")
    void pathsStayInsideTheExplanationTree(@NotNull final FuzzedDataProvider data) {
        final String id = data.consumeRemainingAsString();
        verifyPathOrRejection(NUMERIC, id);
        verifyPathOrRejection(IDENTIFIER, id);
    }

    /**
     * Verifies that one space either rejects an id or derives a contained two-segment path.
     *
     * @param space the code space to test
     * @param id the fuzzed candidate id
     */
    private static void verifyPathOrRejection(@NotNull final CodeSpace space, @NotNull final String id) {
        if (!space.accepts(id)) {
            try {
                space.declare(id, Severity.ERROR, "fuzz code");
                throw new AssertionError("a rejected id was declared");
            } catch (final IllegalArgumentException expected) {
                return;
            }
        }

        final DiagnosticCode code = space.declare(id, Severity.ERROR, "fuzz code");
        final String path = ExplanationSource.resourcePath(code);
        if (!path.startsWith(ROOT + "/") || !path.endsWith(".md") || path.startsWith("/")
                || path.contains("..") || path.indexOf('\\') >= 0) {
            throw new AssertionError("explanation path escaped its resource tree: " + path);
        }
        int separators = 0;
        for (int index = ROOT.length(); index < path.length(); index++) {
            if (path.charAt(index) == '/') {
                separators++;
            }
        }
        if (separators != 2) {
            throw new AssertionError("explanation path did not contain two segments: " + path);
        }
    }
}
