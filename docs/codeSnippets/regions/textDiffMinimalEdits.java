final SourceId unit = SourceId.of(0);
final List<TextEdit> edits = TextDiff.minimalEdits(
        unit, "a\nb\nc\n", "a\nB\nc\nd\n");
return edits.stream()
        .map(edit -> edit.span().start() + ".." + edit.span().end()
                + " -> \"" + edit.replacement().replace("\n", "\\n") + "\"")
        .collect(Collectors.joining("\n"));
