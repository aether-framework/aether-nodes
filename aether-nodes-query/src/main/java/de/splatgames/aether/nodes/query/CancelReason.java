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

package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.ApiStatus;

/**
 * Identifies why an incremental snapshot stopped accepting work.
 *
 * <p>The constants form a frozen set, so hosts may map them to protocol responses with an exhaustive switch. When more
 * than one cause becomes visible, a snapshot permanently reports the first one it observes.
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryCancelledException#reason()
 */
@ApiStatus.Experimental
public enum CancelReason {

    /**
     * An update began preparing a revision newer than the snapshot.
     */
    NEW_REVISION,

    /**
     * The caller-supplied request token requested cancellation.
     */
    REQUESTED,

    /**
     * The owning incremental engine began closing.
     */
    CLOSED
}
