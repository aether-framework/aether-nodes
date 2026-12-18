final PositionEncoding encoding = PositionEncoding.negotiate(
        List.of("utf-8", "utf-16"),
        EnumSet.of(PositionEncoding.UTF_8, PositionEncoding.UTF_16));
final SourceText text = SourceText.of("words.txt", "gr\u00FC\u00DFe\nwelt");
final LineMap lines = text.lines();
final int character = lines.column(5, encoding.columnUnit());
final int offset = lines.offsetOf(0, character, encoding.columnUnit());
// character is 7 UTF-8 bytes; offset is 5 UTF-16 code units.
return offset;
