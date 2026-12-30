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
package de.splatgames.aether.nodes.ide.signature;

import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests signatures, signature help and its trigger as values.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SignatureTest {

    @Test
    @DisplayName("each parameter remembers its place, counted in UTF-16 units also behind an emoji")
    void computesOffsets() {
        final Signature signature = Signature.builder()
                .text("\uD83D\uDE00(").parameter("a").text(", ").parameter("a", Markup.plaintext("second")).text(")")
                .documentation(Markup.markdown("*x*"))
                .build();

        assertThat(signature.label()).isEqualTo("\uD83D\uDE00(a, a)");
        assertThat(signature.documentation()).isEqualTo(Markup.markdown("*x*"));
        assertThat(signature.parameters()).containsExactly(
                SignatureParameter.of(TextRange.of(3, 4)),
                SignatureParameter.of(TextRange.of(6, 7)).withDocumentation(Markup.plaintext("second")));
        assertThatThrownBy(() -> signature.parameters().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a builder stays usable, and a built signature does not change with it")
    void buildsSnapshots() {
        final Signature.Builder builder = Signature.builder().text("f(").parameter("a");
        final Signature first = builder.build();
        final Signature second = builder.text(", ").parameter("b").text(")").build();

        assertThat(first.label()).isEqualTo("f(a");
        assertThat(first.parameters()).hasSize(1);
        assertThat(second.label()).isEqualTo("f(a, b)");
        assertThat(second.parameters()).hasSize(2);
    }

    @Test
    @DisplayName("an empty label and null pieces are rejected and leave the builder unchanged")
    void rejectsInvalidPieces() {
        final Signature.Builder builder = Signature.builder().text("");

        assertThatIllegalArgumentException().isThrownBy(builder::build)
                .withMessage("the label of a signature must not be empty");
        assertThatIllegalArgumentException().isThrownBy(() -> builder.parameter(""))
                .withMessage("the label of a parameter must not be empty");
        assertThatNullPointerException().isThrownBy(() -> builder.parameter(null)).withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> builder.parameter("a", null)).withMessage("documentation");
        assertThatNullPointerException().isThrownBy(() -> builder.text(null)).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> builder.documentation(null)).withMessage("documentation");
        assertThat(builder.text("f").build().parameters()).isEmpty();
    }

    @Test
    @DisplayName("a parameter names a place that is not empty, and place and documentation decide about equality")
    void comparesParameters() {
        final SignatureParameter plain = SignatureParameter.of(TextRange.of(3, 5));
        final SignatureParameter documented = plain.withDocumentation(Markup.plaintext("hidden"));

        assertThat(plain.documentation()).isNull();
        assertThat(documented.label()).isEqualTo(plain.label());
        assertThat(documented).isEqualTo(plain.withDocumentation(Markup.plaintext("hidden")))
                .hasSameHashCodeAs(plain.withDocumentation(Markup.plaintext("hidden")))
                .hasToString("SignatureParameter[3, 5)")
                .isNotEqualTo(plain).isNotEqualTo(SignatureParameter.of(TextRange.of(3, 4))).isNotEqualTo("x");
        assertThatIllegalArgumentException().isThrownBy(() -> SignatureParameter.of(TextRange.empty(3)))
                .withMessage("the label of a parameter must not be empty");
        assertThatNullPointerException().isThrownBy(() -> SignatureParameter.of(null)).withMessage("label");
        assertThatNullPointerException().isThrownBy(() -> plain.withDocumentation(null))
                .withMessage("documentation");
    }

    @Test
    @DisplayName("help needs a signature and indexes that exist in the list and in the active signature")
    void validatesIndexes() {
        final Signature none = Signature.builder().text("f()").build();
        final Signature one = signature("g");
        final List<Signature> source = new ArrayList<>(List.of(none, one));
        final SignatureHelp help = SignatureHelp.of(source, 1);
        source.clear();

        assertThat(help.signatures()).containsExactly(none, one);
        assertThat(help.activeSignature()).isEqualTo(1);
        assertThat(help.activeParameter()).isNull();
        assertThat(help.withActiveParameter(0).activeParameter()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> SignatureHelp.of(List.of(), 0))
                .withMessage("signature help needs at least one signature");
        assertThatIllegalArgumentException().isThrownBy(() -> SignatureHelp.of(List.of(one), 1))
                .withMessage("active signature 1 is outside 0..0");
        assertThatIllegalArgumentException().isThrownBy(() -> SignatureHelp.of(List.of(one), -1));
        assertThatIllegalArgumentException().isThrownBy(() -> help.withActiveParameter(1)).withMessage(
                "active parameter 1 does not exist in a signature with 1 parameters; leave it out for none");
        assertThatIllegalArgumentException().isThrownBy(() -> help.withActiveParameter(-1));
        assertThatIllegalArgumentException().isThrownBy(() ->
                SignatureHelp.of(List.of(none, one), 0).withActiveParameter(0));
    }

    @Test
    @DisplayName("a trigger keeps its kind while it learns what the client shows")
    void buildsTriggers() {
        assertThat(SignatureHelpTrigger.invoked().kind()).isSameAs(SignatureHelpTrigger.Kind.INVOKED);
        assertThat(SignatureHelpTrigger.contentChange().kind()).isSameAs(SignatureHelpTrigger.Kind.CONTENT_CHANGE);
        final SignatureHelpTrigger trigger = SignatureHelpTrigger.character(',')
                .withRetrigger(true).withActiveSignature("f(a)");

        assertThat(trigger.kind()).isSameAs(SignatureHelpTrigger.Kind.CHARACTER);
        assertThat(trigger.character()).isEqualTo(',');
        assertThat(trigger.retrigger()).isTrue();
        assertThat(trigger.activeSignature()).isEqualTo("f(a)");
        assertThat(SignatureHelpTrigger.character(',').retrigger()).isFalse();
        assertThat(SignatureHelpTrigger.character(',').activeSignature()).isNull();
        assertThatNullPointerException().isThrownBy(() -> trigger.withActiveSignature(null)).withMessage("label");
    }

    @Test
    @DisplayName("equal parts give equal values, and descriptions leave out texts of the user")
    void comparesAndDescribes() {
        assertThat(signature("f")).isEqualTo(signature("f")).hasSameHashCodeAs(signature("f"))
                .isNotEqualTo(signature("g")).hasToString("Signature[labelLength=9, parameters=1]");
        final SignatureHelp help = SignatureHelp.of(List.of(signature("f")), 0);
        assertThat(help).isEqualTo(SignatureHelp.of(List.of(signature("f")), 0))
                .hasSameHashCodeAs(SignatureHelp.of(List.of(signature("f")), 0))
                .isNotEqualTo(help.withActiveParameter(0))
                .hasToString("SignatureHelp[signatures=1, activeSignature=0, activeParameter=null]");
        final SignatureHelpTrigger trigger = SignatureHelpTrigger.invoked().withActiveSignature("secret");
        assertThat(trigger).isEqualTo(SignatureHelpTrigger.invoked().withActiveSignature("secret"))
                .hasSameHashCodeAs(SignatureHelpTrigger.invoked().withActiveSignature("secret"))
                .isNotEqualTo(SignatureHelpTrigger.invoked()).isNotEqualTo(trigger.withRetrigger(true))
                .hasToString("SignatureHelpTrigger[kind=INVOKED, character=null, retrigger=false]");
    }

    /**
     * Creates a signature with one parameter.
     *
     * @param name name of the callable
     * @return the signature
     */
    @NotNull
    private static Signature signature(@NotNull final String name) {
        return Signature.builder().text(name + '(').parameter("a: int").text(")").build();
    }
}
