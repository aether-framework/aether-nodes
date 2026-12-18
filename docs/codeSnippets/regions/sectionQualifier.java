final SectionSyntax sections = SectionSyntax.builder()
        .quotedQualifier('"', '\\')
        .build();
final LineClassifier classifier = LineClassifier.of(null, sections, null);
final String text = "[remote \"origin\"]";
final LineShape.Section section = (LineShape.Section) classifier.classify(
        text, 0, text.length(), LineProblemSink.ignoring());
final String name = text.substring(section.name().start(), section.name().end());
final TextRange qualifierRange = Objects.requireNonNull(section.qualifier());
final String qualifier = text.substring(qualifierRange.start(), qualifierRange.end());
// name      -> "remote"
// qualifier -> "origin"
