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

package de.splatgames.aether.nodes.format;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Receives positions around every printed {@link Doc.Annotated} document.
 *
 * <h2>Event contract</h2>
 * Events run synchronously on the printing thread and in output order. Every printed annotated occurrence emits
 * exactly one {@link #enter(Object, PrintPosition)} followed by one {@link #exit(Object, PrintPosition)} with the same
 * annotation instance. Events are strictly nested, so an exit matches the most recent unmatched enter. A shared
 * annotated document printed twice emits two pairs. An annotation inside a line suffix reports where the suffix is
 * actually printed.
 *
 * <p>Successive offsets never decrease, each enter offset is at most its matching exit offset, and no reported offset
 * exceeds the final output length. An enter after generated whitespace already pending from a preceding line break is
 * reported after that whitespace when it is retained; flat spaces created later inside the annotated region remain part
 * of the region. An empty annotation whose pending indentation is discarded reports at the committed position before
 * that indentation.
 *
 * <p>An exception thrown by a callback propagates unchanged from {@link DocPrinter#print(Doc, Appendable, int,
 * DocPrintListener, de.splatgames.aether.nodes.control.Cancellation)}. Output already written remains in the
 * appendable. A callback must not re-enter the same print run; starting an independent print run is permitted.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=annotatedRegions :
 * final int[] range = {-1, -1};
 * final DocPrintListener listener = new DocPrintListener() {
 *     @Override
 *     public void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
 *         range[0] = position.offset();
 *     }
 *
 *     @Override
 *     public void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
 *         range[1] = position.offset();
 *     }
 * };
 * final Doc assignment = Docs.concat(
 *         Docs.text("x = "), Docs.annotated("value", Docs.text("42")), Docs.text(";"));
 * final StringBuilder output = new StringBuilder();
 * DocPrinter.defaults().print(assignment, output, 0, listener, Cancellation.NONE);
 * return output + " value " + range[0] + ".." + range[1];
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PrintPosition
 */
public interface DocPrintListener {

    /**
     * Receives the start of an annotated output region.
     *
     * @param annotation the opaque annotation instance from the document
     * @param position the position at the first retained output of the region
     */
    @ApiStatus.OverrideOnly
    default void enter(@NotNull final Object annotation, @NotNull final PrintPosition position) {
    }

    /**
     * Receives the end of an annotated output region.
     *
     * @param annotation the same opaque instance passed to the matching enter event
     * @param position the position immediately after the region's committed output
     */
    @ApiStatus.OverrideOnly
    default void exit(@NotNull final Object annotation, @NotNull final PrintPosition position) {
    }

    /**
     * Returns the shared listener that discards every event.
     *
     * @return the shared no-op listener
     */
    @NotNull
    @Contract(pure = true)
    static DocPrintListener none() {
        return NoOpDocPrintListener.INSTANCE;
    }
}

/**
 * Provides the identity-compared no-op listener without publishing an interface field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NoOpDocPrintListener implements DocPrintListener {

    /**
     * Shared stateless instance.
     */
    @NotNull
    static final NoOpDocPrintListener INSTANCE = new NoOpDocPrintListener();

    /**
     * Prevents construction outside the holder.
     */
    private NoOpDocPrintListener() {
    }

    /**
     * Returns the public factory expression for the shared listener.
     *
     * @return {@code "DocPrintListener.none()"}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "DocPrintListener.none()";
    }
}
