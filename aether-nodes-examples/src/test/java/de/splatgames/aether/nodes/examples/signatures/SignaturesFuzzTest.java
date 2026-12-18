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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.io.IOException;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Differentially fuzzes both toy parsers and the resolved embedder facade on bounded arbitrary text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturesFuzzTest {

    @FuzzTest
    @DisplayName("bounded signature text never throws and successful combinator parses agree with the hand parser")
    void parsersNeverThrowAndAgree(@NotNull final FuzzedDataProvider data) throws IOException {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 1_024) {
            return;
        }

        final ParseResult<MethodSig> hand = SigParser.tryParse(text);
        final ParseResult<MethodSig> combinator = SigGrammar.tryParse(text);
        final StringBuilder rendered = new StringBuilder();
        final MethodTypeDesc descriptor = HandlerSignatures.parseHandler(text, rendered);

        assertTrue(hand.aborted() || hand.value() != null,
                "the hand-written parser must recover a value unless parsing aborts");
        if (!combinator.hasErrors()) {
            assertFalse(hand.hasErrors(), "combinator success must imply hand-written success");
            assertNotNull(combinator.value(), "a successful combinator root must have a value");
            assertTrue(Objects.equals(combinator.value(), hand.value()),
                    "successful parser values must agree");
        }
        assertEquals(descriptor == null, rendered.indexOf("error[") >= 0,
                "the embedder result and rendered error state must agree");
    }
}
