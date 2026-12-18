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

package de.splatgames.aether.nodes.jvm.line;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-checks the source-debug extension encoder against the JDK's modified-UTF-8 writer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmSmapFuzzTest {

    @FuzzTest
    void attributeMatchesWriteUtf(@NotNull final FuzzedDataProvider data) throws IOException {
        final String text = data.consumeString(20_000);
        final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(buffer)) {
            output.writeUTF(text);
        }
        final byte[] expected = Arrays.copyOfRange(buffer.toByteArray(), 2, buffer.size());

        assertThat(JvmSmap.attribute(text).contents()).containsExactly(expected);
    }
}
