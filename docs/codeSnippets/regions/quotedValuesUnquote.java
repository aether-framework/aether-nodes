final LineFormat format = LineFormat.builder()
        .entries(EntrySyntax.builder().delimiter("=").quotes("\"").build())
        .build();
final SourceUnit unit = SourceUnit.standalone(
        SourceText.of("user.conf", "name = \"Ada\\tLovelace\"\n"));
final Diagnostics diagnostics = Diagnostics.create();
final ClassifiedLine line = format.readAll(unit, diagnostics).getFirst();
final LineShape.Entry entry = (LineShape.Entry) line.shape();
final TextRange valueRange = Objects.requireNonNull(entry.value());
final String value = QuotedValues.unquote(
        line, valueRange, "\"", EscapeSyntax.javaLike(), diagnostics);
final String visible = value.replace("\t", "<TAB>");
final int errors = diagnostics.finish().all().size();
// visible -> "Ada<TAB>Lovelace"
// errors  -> 0
