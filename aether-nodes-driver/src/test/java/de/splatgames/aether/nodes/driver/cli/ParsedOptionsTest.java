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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed parsed-option access, immutable updates, provenance, and action-key contributions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParsedOptionsTest {

    @Test
    @DisplayName("effective values follow repetition policies and declaration defaults")
    void exposesEffectiveValues() {
        final OptionKey<Integer> level = OptionKey.value("--level", ValueParser.integer(0, 9))
                .defaultValue(3).build();
        final OptionKey<String> name = OptionKey.value("--name", ValueParser.string()).build();
        final OptionKey<String> tag = OptionKey.value("--tag", ValueParser.string())
                .repetition(Repetition.APPEND).build();
        final OptionSet set = OptionSet.builder().add(level).add(name).add(tag).build();
        final ParsedOptions options = set.parse(ExpandedArguments.of(
                List.of("--level", "5", "--level", "7", "--tag", "a", "--tag", "b"))).options();

        assertAll(
                () -> assertThat(options.get(level)).isEqualTo(7),
                () -> assertThat(options.find(level)).isEqualTo(7),
                () -> assertThat(options.getAll(level)).containsExactly(7),
                () -> assertThat(options.find(name)).isNull(),
                () -> assertThat(options.getAll(name)).isEmpty(),
                () -> assertThat(options.get(tag)).isEqualTo("b"),
                () -> assertThat(options.getAll(tag)).containsExactly("a", "b"),
                () -> assertThat(set.defaults().get(level)).isEqualTo(3),
                () -> assertThat(set.defaults().getAll(level)).containsExactly(3));
    }

    @Test
    @DisplayName("absent values expose default provenance and reject required access")
    void handlesAbsentValues() {
        final OptionKey<String> name = OptionKey.value("--name", ValueParser.string()).build();
        final OptionSet set = OptionSet.builder().add(name).build();
        final ParsedOptions options = set.defaults();

        assertAll(
                () -> assertThat(options.originOf(name)).isEqualTo(new ValueOrigin.Default()),
                () -> assertThatThrownBy(() -> options.get(name))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("--name"));
    }

    @Test
    @DisplayName("given origins and operands retain encounter order")
    void exposesOriginsAndOperands() {
        final OptionKey<String> name = OptionKey.value("--name", ValueParser.string()).build();
        final OptionSet set = OptionSet.builder().add(name).build();
        final ExpandedArguments arguments = new ExpandedArguments(
                List.of("input", "--name", "value"),
                List.of(new ValueOrigin.CommandLine(0), new ValueOrigin.CommandLine(1),
                        new ValueOrigin.CommandLine(2)),
                de.splatgames.aether.nodes.diagnostic.DiagnosticList.empty());
        final ParsedOptions options = set.parse(arguments).options();

        assertAll(
                () -> assertThat(options.originOf(name)).isEqualTo(new ValueOrigin.CommandLine(1)),
                () -> assertThat(options.operands()).containsExactly("input"),
                () -> assertThat(options.operandOrigins()).containsExactly(new ValueOrigin.CommandLine(0)),
                () -> assertThat(options.toString()).isEqualTo("ParsedOptions[1 values, 1 operands]"));
    }

    @Test
    @DisplayName("foreign keys are rejected by every keyed accessor")
    void rejectsForeignKeys() {
        final OptionKey<String> member = OptionKey.value("--member", ValueParser.string()).build();
        final OptionKey<String> foreign = OptionKey.value("--foreign", ValueParser.string()).build();
        final ParsedOptions options = OptionSet.builder().add(member).build().defaults();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.get(foreign)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.find(foreign)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.getAll(foreign)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.originOf(foreign)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.with(foreign, "x")));
    }

    @Test
    @DisplayName("programmatic values use API origins and continue global sequence")
    void addsProgrammaticValues() {
        final OptionKey<String> name = OptionKey.value("--name", ValueParser.string()).build();
        final OptionKey<String> tag = OptionKey.value("--tag", ValueParser.string())
                .repetition(Repetition.APPEND).build();
        final OptionSet set = OptionSet.builder().add(name).add(tag).build();
        final ParsedOptions parsed = set.parse(ExpandedArguments.of(
                List.of("--name", "first", "--tag", "a"))).options();
        final ParsedOptions updated = parsed.with(name, "second").with(tag, "b");

        assertAll(
                () -> assertThat(parsed.get(name)).isEqualTo("first"),
                () -> assertThat(updated.get(name)).isEqualTo("second"),
                () -> assertThat(updated.getAll(tag)).containsExactly("a", "b"),
                () -> assertThat(updated.originOf(name)).isEqualTo(new ValueOrigin.Api()),
                () -> assertThat(updated.occurrences())
                        .extracting(OptionValue::sequence)
                        .containsExactly(0, 1, 2, 3));
    }

    @Test
    @DisplayName("tracked values produce the pinned canonical action key")
    void writesTrackedValues() {
        final OptionKey<Integer> level = OptionKey.value("--level", ValueParser.integer(0, 9))
                .defaultValue(3).tracking(Tracking.AFFECTS_OUTPUT).build();
        final OptionKey<String> name = OptionKey.value("--name", ValueParser.string())
                .tracking(Tracking.AFFECTS_DIAGNOSTICS).build();
        final OptionKey<Boolean> verbose = OptionKey.flag("--verbose")
                .tracking(Tracking.UNTRACKED).build();
        final OptionKey<String> tag = OptionKey.value("--tag", ValueParser.string())
                .repetition(Repetition.APPEND).tracking(Tracking.AFFECTS_OUTPUT).build();
        final OptionSet set = OptionSet.builder().add(level).add(name).add(verbose).add(tag).build();
        final ParsedOptions options = set.parse(ExpandedArguments.of(
                List.of("--tag", "x", "--verbose", "--tag", "y"))).options();
        final KeyWriter writer = KeyWriter.start("t");

        options.writeTracked(writer);
        final ActionKey key = writer.finish();
        assertAll(
                () -> assertThat(key.digest().toHex())
                        .isEqualTo("7f8ea55183f2f6c6faffcb029aebb29119f29aa50d47491a18572b4a10eedc78"),
                () -> assertThat(writer.describe()).containsExactly(
                        "domain = \"t\"",
                        "\"option --level\" = 1",
                        "\"option --level value\" = \"3\"",
                        "\"option --name\" = 0",
                        "\"option --tag\" = 2",
                        "\"option --tag value\" = \"x\"",
                        "\"option --tag value\" = \"y\""));
    }

    @Test
    @DisplayName("equal explicit and default values contribute equal action keys")
    void canonicalizesDefaultsAndExplicitValuesEqually() {
        final OptionKey<Integer> level = OptionKey.value("--level", ValueParser.integer(0, 9))
                .defaultValue(3).build();
        final OptionSet set = OptionSet.builder().add(level).build();
        final ParsedOptions defaults = set.defaults();
        final ParsedOptions explicit = set.parse(ExpandedArguments.of(List.of("--level", "3"))).options();
        final KeyWriter defaultWriter = KeyWriter.start("d");
        final KeyWriter explicitWriter = KeyWriter.start("d");

        defaults.writeTracked(defaultWriter);
        explicit.writeTracked(explicitWriter);
        assertThat(defaultWriter.finish()).isEqualTo(explicitWriter.finish());
    }

    @Test
    @DisplayName("an all-untracked set leaves a finished writer untouched")
    void leavesFinishedWriterUntouchedWhenNoKeysAreTracked() {
        final OptionKey<Boolean> verbose = OptionKey.flag("--verbose")
                .tracking(Tracking.UNTRACKED).build();
        final ParsedOptions options = OptionSet.builder().add(verbose).build().defaults();
        final KeyWriter writer = KeyWriter.start("d");
        writer.finish();

        options.writeTracked(writer);

        assertThat(writer.describe()).containsExactly("domain = \"d\"");
    }

    @Test
    @DisplayName("unsupported value types require a declared canonical form")
    void rejectsUnsupportedCanonicalValues() {
        final ValueParser<Object> parser = raw -> ParsedValue.ok(new Object());
        final OptionKey<Object> key = OptionKey.value("--object", parser).build();
        final ParsedOptions options = OptionSet.builder().add(key).build().defaults().with(key, new Object());
        assertThatThrownBy(() -> options.writeTracked(KeyWriter.start("d")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("option --object")
                .hasMessageContaining("OptionKey.Builder.canonical");
    }

    @Test
    @DisplayName("unsupported tracked values leave the writer unchanged")
    void preflightsTrackedCanonicalValues() {
        final OptionKey<Integer> first = OptionKey.value("--first", ValueParser.integer(0, 9))
                .defaultValue(1).build();
        final ValueParser<Object> parser = raw -> ParsedValue.ok(new StringBuilder(raw.length()).append(raw));
        final OptionKey<Object> unsupported = OptionKey.value("--thing", parser).build();
        final ParsedOptions options = OptionSet.builder().add(first).add(unsupported).build()
                .defaults().with(unsupported, new StringBuilder(1).append('x'));
        final KeyWriter writer = KeyWriter.start("t");

        assertThatThrownBy(() -> options.writeTracked(writer))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("option --thing");
        assertAll(
                () -> assertThat(writer.describe()).containsExactly("domain = \"t\""),
                () -> assertThat(writer.finish()).isEqualTo(KeyWriter.start("t").finish()));
    }

    @Test
    @DisplayName("null keys, values, and writers are rejected")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullReferences() {
        final OptionKey<String> key = OptionKey.value("--name", ValueParser.string()).build();
        final ParsedOptions options = OptionSet.builder().add(key).build().defaults();
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> options.get(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> options.with(key, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> options.writeTracked(null)));
    }
}
