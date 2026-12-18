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

package de.splatgames.aether.nodes.process.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies locale-independent operating-system family mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OsFamilyTest {

    @Test
    @DisplayName("well-known os.name spellings map to their process families")
    void mapsNames() {
        assertAll(
                () -> assertThat(OsFamily.of("Linux")).isEqualTo(OsFamily.LINUX),
                () -> assertThat(OsFamily.of("Mac OS X")).isEqualTo(OsFamily.MAC),
                () -> assertThat(OsFamily.of("Windows 11")).isEqualTo(OsFamily.WINDOWS),
                () -> assertThat(OsFamily.of("FreeBSD")).isEqualTo(OsFamily.OTHER_POSIX),
                () -> assertThat(OsFamily.WINDOWS.isWindows()).isTrue(),
                () -> assertThat(OsFamily.LINUX.isWindows()).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> OsFamily.of(null))
                        .withMessage("name"));
    }
}
