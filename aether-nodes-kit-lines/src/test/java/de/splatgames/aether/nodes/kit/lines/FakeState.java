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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.NotNull;

/**
 * Supplies literal continuation-state values to strategy unit tests.
 *
 * @param headLine the physical head number
 * @param headStart the physical head start
 * @param headIndentWidth the head indentation width
 * @param headContentEnd the head content end
 * @param pieceCount the current piece count
 * @param pendingMarker whether a marker is pending
 * @param pendingMarkerStart the pending marker offset or sentinel
 * @param logicalLength the current logical length
 * @param isTentative whether lines are staged
 * @author Erik Pförtner
 * @since 0.1.0
 */
record FakeState(int headLine,
        int headStart,
        int headIndentWidth,
        int headContentEnd,
        int pieceCount,
        boolean pendingMarker,
        int pendingMarkerStart,
        int logicalLength,
        boolean isTentative
) implements ContinuationState {

    /**
     * Creates a minimal state with the selected head indentation and marker state.
     *
     * @param headIndentWidth the head indentation width
     * @param pendingMarker whether a marker is pending
     * @return a one-piece non-tentative state
     */
    @NotNull
    static FakeState of(final int headIndentWidth, final boolean pendingMarker) {
        return new FakeState(
                0,
                0,
                headIndentWidth,
                1,
                1,
                pendingMarker,
                pendingMarker ? 0 : Continuation.NO_MARKER,
                1,
                false);
    }
}
