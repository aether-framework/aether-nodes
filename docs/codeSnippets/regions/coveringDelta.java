final List<TextReplacement> replacements = List.of(
        new TextReplacement(TextRange.of(0, 1), "x"),
        new TextReplacement(TextRange.of(5, 6), "y"));
return TextDelta.covering(replacements);
