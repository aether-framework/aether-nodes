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

/**
 * Exports generated mappings as Source Map v3 JSON or JSR-45 SMAP text.
 *
 * <p>Source Map v3 uses zero-based generated and original lines with UTF-16 columns. SMAP uses one-based lines and has
 * no column information. Exporters resolve source provenance only when called, allowing one generated map to be written
 * against original expansion text or editable display locations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.emit.sourcemap;
