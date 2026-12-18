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

package de.splatgames.aether.nodes.emit;

import org.jetbrains.annotations.ApiStatus;

/**
 * Delimits text generated for one source span.
 *
 * <p>A region belongs to the {@link CodeWriter} that opened it and is confined to that writer's thread. Closing the
 * region records its {@link Mapping}. Regions nest in last-in, first-out order: an outer region cannot close while an
 * inner region remains open. Closing the same region more than once has no effect.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeWriter#mapped(de.splatgames.aether.nodes.source.Span)
 */
@ApiStatus.NonExtendable
public interface MappedRegion extends AutoCloseable {

    /**
     * Closes the region and records its generated range.
     *
     * @throws IllegalStateException if a region opened later on the same writer is still open
     */
    @Override
    void close();
}
