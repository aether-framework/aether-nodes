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

package de.splatgames.aether.nodes.driver;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies a compiler driver to build-tool integrations through {@link java.util.ServiceLoader}.
 *
 * <p>An implementation has a public no-argument constructor and is registered in
 * {@code META-INF/services/de.splatgames.aether.nodes.driver.CompilerDriverProvider}. The provider's language matches
 * {@code create().identity().language()} and uses the grammar {@code [a-z][a-z0-9-]{0,63}}. Integrations may call
 * {@link #create()} more than once; each call may return a new driver.
 *
 * <h2>Provider declaration</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=compilerDriverProvider :
 * public static final class CalcProvider implements CompilerDriverProvider {
 *     public CalcProvider() {
 *     }
 *
 *     @Override
 *     public String language() {
 *         return "calc";
 *     }
 *
 *     @Override
 *     public CompilerDriver create() {
 *         return createCalcDriver();
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>Implementations define the thread-safety of {@link #create()}; build tools do not assume calls are serialized.
 * Framework code does not discover providers itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see java.util.ServiceLoader
 */
@ApiStatus.OverrideOnly
public interface CompilerDriverProvider {

    /**
     * Returns the stable language name used to select the provider.
     *
     * @return name matching {@code [a-z][a-z0-9-]{0,63}} and equal to the created driver's language
     */
    @NotNull
    String language();

    /**
     * Creates a configured driver for the declared language.
     *
     * @return usable compiler driver; repeated calls may return different instances
     */
    @NotNull
    CompilerDriver create();
}
