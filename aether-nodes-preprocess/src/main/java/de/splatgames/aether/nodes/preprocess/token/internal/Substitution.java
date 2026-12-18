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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Executes declarative replacement-list substitution into session row storage.
 *
 * <p>The item program is walked iteratively. Empty operands adjacent to paste become placemarkers, paste chains fold
 * left-to-right, ordinary parameters use pre-expanded rows, and optional-group contents are processed only when the
 * pre-expanded variadic argument is non-empty. Temporary row ownership is transferred without double-counting the
 * session's live-row bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Substitution {

    /**
     * Prevents construction of the stateless substitution helper.
     */
    private Substitution() {
        throw new AssertionError("no instances");
    }

    /**
     * Substitutes one compiled invocation without rescanning its output.
     *
     * @param session owning token session
     * @param macro compiled declarative macro
     * @param raw raw argument rows by parameter index
     * @param expanded pre-expanded rows by parameter index, with {@code null} for unneeded parameters
     * @param callSite public invocation call site
     * @return newly allocated substitution rows
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalStateException if a token SPI violates its result contract
     */
    @NotNull
    public static Rows substitute(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(macro, "macro");
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(expanded, "expanded");
        Objects.requireNonNull(callSite, "callSite");
        final Rows result = processItems(session, macro, macro.items(), raw, expanded, callSite, true, true);
        boolean completed = false;
        try {
            session.commitInvocationOutput(macro.definition().name(), callSite, result.size());
            completed = true;
            return result;
        } finally {
            if (!completed) {
                session.releaseLiveRows(result.size());
            }
        }
    }

    /**
     * Processes one top-level or optional-group item list.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param items item list
     * @param raw raw arguments
     * @param expanded expanded arguments
     * @param callSite invocation call site
     * @param drop whether to remove final placemarkers in this item-list result
     * @param limitInvocation whether completed top-level rows check the invocation limit
     * @return accounted output rows
     * @throws IllegalStateException if the compiled item list ends with a paste operator
     */
    @NotNull
    private static Rows processItems(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final List<CompiledMacro.Item> items,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite,
            final boolean drop,
            final boolean limitInvocation) {
        final Rows output = new Rows(Math.max(1, items.size()));
        CompiledMacro.Item pendingPaste = null;
        boolean completed = false;
        try {
            for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
                session.rowOperation(callSite);
                final CompiledMacro.Item item = items.get(itemIndex);
                if (item.kind() == CompiledMacro.ItemKind.PASTE) {
                    pendingPaste = item;
                    continue;
                }
                final Rows sequence = produceItem(
                        session, macro, items, itemIndex, raw, expanded, callSite);
                if (sequence.size() == 0 && adjacentToPaste(items, itemIndex)) {
                    appendPlacemarker(session, macro, item, sequence, callSite);
                }
                try {
                    if (pendingPaste == null) {
                        transfer(session, sequence, 0, output, callSite);
                    } else {
                        mergePaste(session, macro, pendingPaste, output, sequence, callSite);
                        pendingPaste = null;
                    }
                } finally {
                    if (sequence.size() > 0) {
                        session.releaseLiveRows(sequence.size());
                        sequence.clear();
                    }
                }
                if (limitInvocation && pendingPaste == null && !containsPlacemarker(output)) {
                    session.checkInvocationOutput(macro.definition().name(), callSite, output.size());
                }
            }
            if (pendingPaste != null) {
                throw new IllegalStateException("compiled replacement list ends with paste");
            }
            if (drop) {
                dropPlacemarkers(session, output, callSite);
            }
            if (limitInvocation) {
                session.checkInvocationOutput(macro.definition().name(), callSite, output.size());
            }
            completed = true;
            return output;
        } finally {
            if (!completed) {
                session.releaseLiveRows(output.size());
            }
        }
    }

    /**
     * Produces one non-paste item's accounted row sequence.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param items containing item list
     * @param itemIndex item index
     * @param raw raw arguments
     * @param expanded expanded arguments
     * @param callSite invocation call site
     * @return accounted sequence
     * @throws IllegalStateException if {@code itemIndex} denotes a paste operator
     */
    @NotNull
    private static Rows produceItem(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final List<CompiledMacro.Item> items,
            final int itemIndex,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite) {
        final CompiledMacro.Item item = items.get(itemIndex);
        return switch (item.kind()) {
            case TOKEN -> bodySequence(session, macro, item, callSite);
            case PARAMETER -> parameterSequence(
                    session, macro, item, adjacentToPaste(items, itemIndex), raw, expanded, callSite);
            case STRINGIZE -> stringize(
                    session, macro, item, raw[item.parameterIndex()], false, callSite);
            case GROUP -> groupSequence(session, macro, item, raw, expanded, callSite);
            case STRINGIZE_GROUP -> stringizeGroup(session, macro, item, raw, expanded, callSite);
            case PASTE -> throw new IllegalStateException("paste item cannot produce a sequence");
        };
    }

    /**
     * Creates one literal body-token sequence.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item literal item
     * @param callSite invocation call site
     * @return one accounted row
     */
    @NotNull
    private static Rows bodySequence(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Span callSite) {
        final Rows result = new Rows(1);
        final CompiledMacro.BodyToken token = macro.body().get(item.bodyIndex());
        final int auxiliary = (token.spaceBefore() ? Rows.SPACE_BEFORE : 0) | Rows.ROLE_DEFINITION;
        result.append(
                token.kind().id(), token.flags(), auxiliary, 0, 0,
                token.spellingUnit().id().index(), token.spellingStart(), token.spellingEnd(),
                token.spellingUnit().id().index(), token.spellingStart(), token.spellingEnd(),
                macro.sequence(), item.bodyIndex());
        accountProduced(session, macro, callSite, result);
        return result;
    }

    /**
     * Copies one raw or expanded parameter occurrence.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item parameter item
     * @param pasted whether this occurrence touches paste
     * @param raw raw arguments
     * @param expanded expanded arguments
     * @param callSite invocation call site
     * @return accounted parameter rows, possibly empty
     */
    @NotNull
    private static Rows parameterSequence(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            final boolean pasted,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite) {
        final int parameter = item.parameterIndex();
        final Rows source = pasted
                ? raw[parameter]
                : Objects.requireNonNull(expanded[parameter], "expanded parameter");
        return copyArgument(session, macro, item, source, callSite);
    }

    /**
     * Processes one optional variadic group.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item group item
     * @param raw raw arguments
     * @param expanded expanded arguments
     * @param callSite invocation call site
     * @return accounted group rows or one placemarker when absent
     */
    @NotNull
    private static Rows groupSequence(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite) {
        final Rows variadic = Objects.requireNonNull(
                expanded[macro.namedParameters()], "expanded variadic argument");
        if (variadic.size() == 0) {
            final Rows absent = new Rows(1);
            appendPlacemarker(session, macro, item, absent, callSite);
            return absent;
        }
        final Rows result = processItems(
                session, macro, item.groupItems(), raw, expanded, callSite, false, false);
        applyOccurrencePrefix(result, macro.body().get(item.bodyIndex()));
        return result;
    }

    /**
     * Processes and stringizes optional variadic-group contents.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item stringized group item
     * @param raw raw arguments
     * @param expanded expanded arguments
     * @param callSite invocation call site
     * @return accounted string token or recovery rows
     */
    @NotNull
    private static Rows stringizeGroup(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Rows[] raw,
            @NotNull final Rows[] expanded,
            @NotNull final Span callSite) {
        final Rows variadic = Objects.requireNonNull(
                expanded[macro.namedParameters()], "expanded variadic argument");
        final Rows contents = variadic.size() == 0
                ? new Rows(0)
                : processItems(
                        session, macro, item.groupItems(), raw, expanded, callSite, true, false);
        return stringize(session, macro, item, contents, true, callSite);
    }

    /**
     * Applies a stringize rule and validates its exact single-token result.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item stringize item
     * @param operand operand rows
     * @param transferable whether operand ownership may become recovery output
     * @param callSite invocation call site
     * @return accounted string token or operand recovery rows
     */
    @NotNull
    private static Rows stringize(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Rows operand,
            final boolean transferable,
            @NotNull final Span callSite) {
        boolean retainedOperand = false;
        try {
            final RowInput input = new RowInput(session, operand, callSite);
            final TokenSlice slice = TokenSlice.of(input, 0, input.size() - 1);
            final StringizeRule rule = Objects.requireNonNull(
                    session.config().stringizeRule(), "active stringize rule");
            final String spelling = rule.stringize(slice);
            final SyntaxKind kind = spelling == null ? null : session.singleTokenKind(spelling);
            if (kind == null) {
                session.reportStringizeFailure(macro, item);
                if (transferable) {
                    retainedOperand = true;
                    return operand;
                }
                return copyArgument(session, macro, item, operand, callSite);
            }
            final int operatorIndex = item.kind() == CompiledMacro.ItemKind.STRINGIZE_GROUP
                    ? item.bodyIndex() - 1 : item.bodyIndex();
            final CompiledMacro.BodyToken operator = macro.body().get(operatorIndex);
            final Span stored = session.appendScratch(spelling, callSite);
            final Rows result = new Rows(1);
            final int auxiliary = (operator.spaceBefore() ? Rows.SPACE_BEFORE : 0) | Rows.ROLE_SPELLED;
            result.append(
                    kind.id(), operator.flags(), auxiliary, 0, 0,
                    callSite.unit().index(), callSite.start(), callSite.end(),
                    stored.unit().index(), stored.start(), stored.end(), -1, -1);
            accountProduced(session, macro, callSite, result);
            return result;
        } finally {
            if (transferable && !retainedOperand && operand.size() > 0) {
                session.releaseLiveRows(operand.size());
                operand.clear();
            }
        }
    }

    /**
     * Copies argument rows and applies one body occurrence's leading separation.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item body occurrence
     * @param source argument rows
     * @param callSite invocation call site
     * @return accounted copy
     */
    @NotNull
    private static Rows copyArgument(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Rows source,
            @NotNull final Span callSite) {
        final Rows result = new Rows(source.size());
        final int bodyIndex = item.kind() == CompiledMacro.ItemKind.STRINGIZE_GROUP
                ? item.bodyIndex() - 1 : item.bodyIndex();
        final boolean spaceBefore = macro.body().get(bodyIndex).spaceBefore();
        for (int index = 0; index < source.size(); index++) {
            session.rowOperation(callSite);
            final int target = result.appendFrom(source, index);
            int auxiliary = result.auxiliary(target)
                    & ~(Rows.ROLE_DEFINITION | Rows.PLACEMARKER);
            if (index == 0) {
                auxiliary = spaceBefore
                        ? auxiliary | Rows.SPACE_BEFORE
                        : auxiliary & ~Rows.SPACE_BEFORE;
            }
            result.auxiliary(target, auxiliary);
            accountProduced(session, macro, callSite, result);
        }
        return result;
    }

    /**
     * Applies one group's leading body spacing to its first produced row.
     *
     * @param rows group rows
     * @param occurrence optional-name body token
     */
    private static void applyOccurrencePrefix(@NotNull final Rows rows,
            @NotNull final CompiledMacro.BodyToken occurrence) {
        if (rows.size() == 0) {
            return;
        }
        final int auxiliary = occurrence.spaceBefore()
                ? rows.auxiliary(0) | Rows.SPACE_BEFORE
                : rows.auxiliary(0) & ~Rows.SPACE_BEFORE;
        rows.auxiliary(0, auxiliary);
    }

    /**
     * Appends one accounted internal placemarker.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param item body occurrence
     * @param destination destination sequence
     * @param callSite invocation call site
     */
    private static void appendPlacemarker(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item item,
            @NotNull final Rows destination,
            @NotNull final Span callSite) {
        final CompiledMacro.BodyToken token = macro.body().get(item.bodyIndex());
        final int auxiliary = Rows.PLACEMARKER | (token.spaceBefore() ? Rows.SPACE_BEFORE : 0);
        destination.append(-1, token.flags(), auxiliary, 0, 0,
                -1, 0, 0, -1, 0, 0, -1, -1);
        session.addLiveRows(1, macro.definition().name(), callSite);
    }

    /**
     * Transfers a sequence suffix into another store without changing accounted ownership.
     *
     * @param session owning session
     * @param source source sequence
     * @param from inclusive source index
     * @param destination destination rows
     * @param callSite invocation call site
     */
    private static void transfer(@NotNull final TokenSession session,
            @NotNull final Rows source,
            final int from,
            @NotNull final Rows destination,
            @NotNull final Span callSite) {
        for (int index = from; index < source.size(); index++) {
            session.rowOperation(callSite);
            destination.appendFrom(source, index);
        }
        source.clear();
    }

    /**
     * Applies one pending paste between the output tail and a sequence head.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param paste paste operator item
     * @param output preceding output
     * @param sequence following sequence
     * @param callSite invocation call site
     * @throws IllegalStateException if the operands or pasted token violate the compiled-rule contract
     */
    private static void mergePaste(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final CompiledMacro.Item paste,
            @NotNull final Rows output,
            @NotNull final Rows sequence,
            @NotNull final Span callSite) {
        if (output.size() == 0 || sequence.size() == 0) {
            throw new IllegalStateException("paste operands did not produce rows");
        }
        final int left = output.size() - 1;
        final boolean leftPlacemarker = isPlacemarker(output, left);
        final boolean rightPlacemarker = isPlacemarker(sequence, 0);
        if (leftPlacemarker) {
            output.truncate(left);
            transfer(session, sequence, 0, output, callSite);
            session.releaseLiveRows(1);
            return;
        }
        if (rightPlacemarker) {
            session.releaseLiveRows(1);
            transfer(session, sequence, 1, output, callSite);
            return;
        }

        final String leftText = session.text(output, left);
        final String rightText = session.text(sequence, 0);
        final SyntaxKind kind = session.config().pasteRule().glue(leftText, rightText);
        if (kind == null) {
            session.reportInvalidPaste(macro, paste, callSite, leftText, rightText);
            transfer(session, sequence, 0, output, callSite);
            return;
        }
        if (kind.registry() != session.config().vocabulary().registry()
                || !kind.isToken() || kind.isTrivia() || kind.isEof()) {
            throw new IllegalStateException("paste rule returned an invalid token kind: " + kind);
        }

        final int flags = output.flags(left);
        final int auxiliary = output.auxiliary(left) & Rows.SPACE_BEFORE | Rows.ROLE_SPELLED;
        final int hideSet = session.intersectHideSets(output.hideSet(left), sequence.hideSet(0));
        final int depth = Math.max(output.depth(left), sequence.depth(0));
        final Span first = session.appendScratch(leftText, callSite);
        final Span second = session.appendScratch(rightText, callSite);
        if (!first.unit().equals(second.unit()) || first.end() != second.start()) {
            throw new IllegalStateException("pasted scratch spellings are not contiguous");
        }
        output.truncate(left);
        output.append(
                kind.id(), flags, auxiliary, hideSet, depth,
                callSite.unit().index(), callSite.start(), callSite.end(),
                first.unit().index(), first.start(), second.end(), -1, -1);
        session.releaseLiveRows(1);
        transfer(session, sequence, 1, output, callSite);
    }

    /**
     * Removes placemarkers in place and releases their live-row ownership.
     *
     * @param session owning session
     * @param rows substituted rows
     * @param callSite invocation call site
     */
    private static void dropPlacemarkers(@NotNull final TokenSession session,
            @NotNull final Rows rows,
            @NotNull final Span callSite) {
        int target = 0;
        for (int index = 0; index < rows.size(); index++) {
            session.rowOperation(callSite);
            if (isPlacemarker(rows, index)) {
                session.releaseLiveRows(1);
            } else {
                if (target != index) {
                    rows.replaceFrom(target, rows, index);
                }
                target++;
            }
        }
        rows.truncate(target);
    }

    /**
     * Reports whether a partial substitution retains a temporary paste operand.
     *
     * @param rows partial substitution result
     * @return whether a placemarker awaits a later paste or final removal
     */
    private static boolean containsPlacemarker(@NotNull final Rows rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (isPlacemarker(rows, index)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether one row is an internal placemarker.
     *
     * @param rows containing rows
     * @param index row index
     * @return whether the placemarker bit is set
     */
    private static boolean isPlacemarker(@NotNull final Rows rows, final int index) {
        return (rows.auxiliary(index) & Rows.PLACEMARKER) != 0;
    }

    /**
     * Reports whether one item touches a paste operator in its own item list.
     *
     * @param items containing item list
     * @param index item index
     * @return whether a paste item is adjacent
     */
    private static boolean adjacentToPaste(@NotNull final List<CompiledMacro.Item> items,
            final int index) {
        return index > 0 && items.get(index - 1).kind() == CompiledMacro.ItemKind.PASTE
                || index + 1 < items.size()
                && items.get(index + 1).kind() == CompiledMacro.ItemKind.PASTE;
    }

    /**
     * Accounts for one temporary substitution row.
     *
     *
     * <p>Invocation output is counted only after all paste and placemarker processing is complete, because temporary
     * operands can merge into one final row or disappear entirely.
     *
     * @param session owning session
     * @param macro compiled macro
     * @param callSite invocation call site
     * @param output containing the newly retained row
     * @throws IllegalStateException if {@code output} has no retained row
     */
    private static void accountProduced(@NotNull final TokenSession session,
            @NotNull final CompiledMacro macro,
            @NotNull final Span callSite,
            @NotNull final Rows output) {
        if (output.size() == 0) {
            throw new IllegalStateException("temporary substitution output did not retain a row");
        }
        session.addLiveRows(1, macro.definition().name(), callSite);
    }
}
