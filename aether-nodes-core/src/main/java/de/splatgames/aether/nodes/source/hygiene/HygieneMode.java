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

package de.splatgames.aether.nodes.source.hygiene;

import de.splatgames.aether.nodes.source.SourceOrigin;

/**
 * Reserves the name-resolution transparency of an expanded unit for a hygiene layer.
 *
 * <p>Core records the mode but does not interpret it. The set and declaration order are closed forever: no constant is
 * ever added or reordered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Hygiene
 * @see SourceOrigin.Expanded
 */
public enum HygieneMode {

    /**
     * Disables hygiene so expanded names behave as call-site text.
     */
    NONE,

    /**
     * Makes names transparent to the call-site context.
     */
    CALL_SITE,

    /**
     * Uses semi-opaque mixed-site name resolution.
     */
    MIXED_SITE,

    /**
     * Uses opaque definition-site name resolution.
     */
    DEF_SITE
}
