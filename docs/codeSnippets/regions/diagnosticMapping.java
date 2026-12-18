final FileId file = new FileId(0);
final SourceText text = SourceText.of("example", "let x\n");
final Diagnostic warning = Diagnostic.builder(
        SourceCodes.MALFORMED_INPUT_REPLACED, Message.text("invalid bytes replaced")).build();
final FileDiagnostic located = new FileDiagnostic(
        file, TextRange.of(0, 3), warning, List.of());
final DiagnosticMapper mapper = DiagnosticMapper.of(ClientCapabilities.empty(), "tiny");
final LspDiagnostic mapped = mapper.map(
        located, ignored -> "file:///example.tiny", ignored -> PositionConverter.of(text));
return Json.write(LspDiagnostic.CODEC.encode(mapped));
