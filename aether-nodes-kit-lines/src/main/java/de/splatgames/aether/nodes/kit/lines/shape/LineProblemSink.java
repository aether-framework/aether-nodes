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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.kit.lines.LineProblemKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Receives malformed-line problems synchronously while one line is classified.
 *
 * <p>Callbacks occur on the classifying thread in ascending {@code start} order. Every reported range is non-empty and
 * lies inside the classified input range, using that input's UTF-16 coordinates. An exception thrown by a callback
 * propagates from the classification operation unchanged.
 *
 * <h2>Thread safety</h2>
 * The interface imposes no thread-safety requirement because a classifier calls it only on the calling thread. The
 * shared sink returned by {@link #ignoring()} is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineClassifier#classify(String, int, int, LineProblemSink)
 */
@FunctionalInterface
public interface LineProblemSink {

    /**
     * Receives one problem and its non-empty range.
     *
     * @param kind the problem classification and diagnostic-code mapping
     * @param start the inclusive UTF-16 offset in the classified input
     * @param end the exclusive UTF-16 offset in the classified input
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws RuntimeException if an implementation deliberately aborts classification
     */
    @ApiStatus.OverrideOnly
    void problem(@NotNull final LineProblemKind kind,
            @Range(from = 0, to = Integer.MAX_VALUE) final int start,
            @Range(from = 0, to = Integer.MAX_VALUE) final int end
    );

    /**
     * Returns the shared sink that discards every problem.
     *
     * @return the immutable shared ignoring sink
     */
    @Contract(pure = true)
    @NotNull
    static LineProblemSink ignoring() {
        return IgnoringLineProblemSink.INSTANCE;
    }
}

/**
 * Supplies a stable shared ignoring sink without exposing a lambda's runtime-specific representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum IgnoringLineProblemSink implements LineProblemSink {

    /**
     * The only ignoring sink instance.
     */
    INSTANCE;

    /**
     * Discards one valid problem report.
     *
     * @param kind the ignored problem kind
     * @param start the ignored inclusive start
     * @param end the ignored exclusive end
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Override
    public void problem(@NotNull final LineProblemKind kind, final int start, final int end) {
        Objects.requireNonNull(kind, "kind");
    }
}
