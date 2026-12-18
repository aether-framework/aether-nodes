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
 * Connects configuration example files to the IntelliJ Platform's Language Server Protocol client.
 *
 * <p>{@code ExampleIdentity} holds the values an author changes first.
 * {@link de.splatgames.aether.nodes.intellij.ExampleFileType} keeps matching files in the plain-text language,
 * {@code ExampleServerLocation} selects the process inputs, {@code ExampleClientDescriptor} describes the project-wide
 * client, and {@link de.splatgames.aether.nodes.intellij.ExampleLspIntegrationProvider} starts it when a matching file
 * opens.
 */
package de.splatgames.aether.nodes.intellij;
