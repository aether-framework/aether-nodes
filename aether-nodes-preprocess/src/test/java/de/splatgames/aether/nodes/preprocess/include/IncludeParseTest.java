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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies defensive copying and validation of loader parse values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeParseTest {

    @Test
    @DisplayName("request lists are copied in order and exposed as unmodifiable")
    void copiesRequestList() {
        final IncludeRequest first = new IncludeRequest(Span.of(0, 0, 1), "a");
        final IncludeRequest second = new IncludeRequest(Span.of(0, 1, 2), "b");
        final List<IncludeRequest> source = new ArrayList<>();
        source.add(first);
        final IncludeParse<String> parse = new IncludeParse<>("value", source);
        source.add(second);

        assertAll(
                () -> assertThat(parse.requests()).containsExactly(first),
                () -> assertThatThrownBy(() -> parse.requests().add(second))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("value, request list, and request elements reject null")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls() {
        final IncludeRequest request = new IncludeRequest(Span.of(0, 0, 1), "a");
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeParse<>(null, List.of(request)))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeParse<>("value", null))
                        .withMessage("requests"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new IncludeParse<>("value", java.util.Arrays.asList(request, null))));
    }
}
