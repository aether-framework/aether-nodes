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

package de.splatgames.aether.nodes.intellij;

import com.intellij.openapi.fileTypes.FileType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;

/**
 * Associates {@code *.conf} files with the configuration example while retaining the plain-text language.
 *
 * <p>The IntelliJ Platform requests LSP semantic tokens for plain-text and TextMate files. Implementing
 * {@code LanguageFileType} would give the file a custom language and disable that default request. A plugin that adds a
 * native language must also provide an LSP semantic-token customizer that enables requests for that language.
 *
 * <p>The single instance is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileType
 */
public final class ExampleFileType implements FileType {

    /**
     * File-type instance named by the {@code fieldName} attribute in {@code plugin.xml}.
     */
    @NotNull
    public static final ExampleFileType INSTANCE = new ExampleFileType();

    /**
     * Prevents creation of additional immutable file-type instances.
     */
    private ExampleFileType() {
    }

    /**
     * Returns the stable name that must equal the file-type registration name.
     *
     * @return {@code Conf}
     */
    @Override
    @NotNull
    public String getName() {
        return ExampleIdentity.DISPLAY_NAME;
    }

    /**
     * Returns the human-readable description used by file-type settings.
     *
     * @return the configuration example description
     */
    @Override
    @NotNull
    public String getDescription() {
        return "Aether Nodes configuration example";
    }

    /**
     * Returns the extension registered for configuration files, without a leading dot.
     *
     * @return {@code conf}
     */
    @Override
    @NotNull
    public String getDefaultExtension() {
        return ExampleIdentity.FILE_EXTENSION;
    }

    /**
     * Returns no icon so the IDE uses its default text-file presentation.
     *
     * @return {@code null}
     */
    @Override
    @Nullable
    public Icon getIcon() {
        return null;
    }

    /**
     * Reports that configuration files contain text.
     *
     * @return {@code false}
     */
    @Override
    public boolean isBinary() {
        return false;
    }
}
