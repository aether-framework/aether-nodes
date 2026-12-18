final SourceText text = SourceText.of("list.txt", "alpha\r\nbeta\rgamma\n");
final LineMap lines = text.lines();
final List<String> contents = new ArrayList<>();
for (int line = 0; line < lines.lineCount(); line++) {
    contents.add(text.slice(lines.lineStart(line), lines.lineContentEnd(line)));
}
// ["alpha", "beta", "gamma", ""]
return List.copyOf(contents);
