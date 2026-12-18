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

package de.splatgames.aether.nodes.jvm.output;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies portable path claims, conflict messages, and deep iterative trie walks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntryClaimsTest {

    @Test
    @DisplayName("rejects a duplicate exact path")
    void rejectsDuplicate() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("a/B.class");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("a/B.class"))
                .withMessage("path \"a/B.class\" was already written");
    }

    @Test
    @DisplayName("rejects a file spelling that differs only by folded letter case")
    void rejectsFileCaseConflict() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("a/B.class");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("a/b.class"))
                .withMessage("path \"a/b.class\" conflicts by letter case with \"a/B.class\"");
    }

    @Test
    @DisplayName("rejects a directory spelling that differs only by folded letter case")
    void rejectsDirectoryCaseConflict() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("Foo/X.class");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("foo/Y.class"))
                .withMessage("path \"foo/Y.class\" conflicts by letter case with \"Foo/X.class\""
                        + " in directory \"Foo\"");
    }

    @Test
    @DisplayName("rejects a path below an existing file")
    void rejectsFileAbove() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("a");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("a/b"))
                .withMessage("path \"a/b\" lies below the file \"a\"");
    }

    @Test
    @DisplayName("rejects a file path already established as a directory")
    void rejectsDirectoryAtPath() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("a/b");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("a"))
                .withMessage("path \"a\" is a directory of \"a/b\"");
    }

    @Test
    @DisplayName("checking a path never registers it")
    void checkDoesNotRegister() {
        final EntryClaims claims = new EntryClaims();

        assertThatNoException().isThrownBy(() -> claims.check("a/B.class"));
        assertThatNoException().isThrownBy(() -> claims.check("a/B.class"));
        assertThatNoException().isThrownBy(() -> claims.claim("a/B.class"));
    }

    @Test
    @DisplayName("reserves the generated manifest and every descendant spelling")
    void reservesGeneratedManifest() {
        final EntryClaims claims = EntryClaims.withGeneratedManifest();
        final String message = " is reserved for the generated META-INF/MANIFEST.MF";

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("META-INF/MANIFEST.MF"))
                .withMessage("path \"META-INF/MANIFEST.MF\"" + message);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("meta-inf/manifest.mf"))
                .withMessage("path \"meta-inf/manifest.mf\"" + message);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("META-INF/MANIFEST.MF/x"))
                .withMessage("path \"META-INF/MANIFEST.MF/x\"" + message);
    }

    @Test
    @DisplayName("the generated manifest establishes its directory spelling")
    void manifestEstablishesDirectorySpelling() {
        final EntryClaims claims = EntryClaims.withGeneratedManifest();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claims.claim("meta-inf/x.txt"))
                .withMessage("path \"meta-inf/x.txt\" conflicts by letter case with \"META-INF/MANIFEST.MF\""
                        + " in directory \"META-INF\"");
        assertThatNoException().isThrownBy(() -> claims.claim("META-INF/x.txt"));
    }

    @Test
    @DisplayName("uses simple folding rather than full Unicode folding")
    void usesSimpleUnicodeFold() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("STRASSE.class");

        assertThatNoException().isThrownBy(() -> claims.claim("straße.class"));
    }

    @Test
    @DisplayName("folds Kelvin signs and NFC-equivalent spellings")
    void foldsKelvinAndNfc() {
        final EntryClaims kelvin = new EntryClaims();
        kelvin.claim("K.class");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> kelvin.claim("K.class"))
                .withMessage("path \"K.class\" conflicts by letter case with \"K.class\"");

        final EntryClaims nfc = new EntryClaims();
        nfc.claim("é.class");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> nfc.claim("é.class"))
                .withMessage("path \"é.class\" conflicts by letter case with \"é.class\"");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("claims 400 paths of 2000 directory segments within the linear bound")
    void claimsManyDeepPathsPromptly() {
        final EntryClaims claims = new EntryClaims();
        final String suffix = "x/".repeat(1_999) + "C.class";
        for (int index = 0; index < 400; index++) {
            claims.claim("s" + index + '/' + suffix);
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("claims one path of 20000 segments without recursive traversal")
    void claimsOneVeryDeepPathPromptly() {
        final EntryClaims claims = new EntryClaims();
        claims.claim("x/".repeat(19_999) + "C.class");
    }

    @Test
    @DisplayName("rejects null paths")
    void rejectsNullPath() {
        final EntryClaims claims = new EntryClaims();
        assertThatNullPointerException().isThrownBy(() -> claims.check(null)).withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> claims.claim(null)).withMessage("path");
    }
}
