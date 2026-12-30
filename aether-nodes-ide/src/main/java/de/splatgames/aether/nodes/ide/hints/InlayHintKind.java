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
package de.splatgames.aether.nodes.ide.hints;

/**
 * Says what an inlay hint shows, so that an editor can style it and offer a switch for it.
 *
 * <p>The enum may grow. A {@code switch} over it needs a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see InlayHint#kind()
 */
public enum InlayHintKind {
    /**
     * Type of something that is written without one.
     */
    TYPE,
    /**
     * Name of the parameter that an argument belongs to.
     */
    PARAMETER,
    /**
     * Anything else, such as a converted unit.
     */
    OTHER
}
