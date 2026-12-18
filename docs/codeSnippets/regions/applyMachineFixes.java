final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of("/main", "eighty"));
final Suggestion fix = Suggestion.of(
        Message.text("replace with a number"),
        Applicability.MACHINE_APPLICABLE,
        List.of(TextEdit.replace(unit.span(), "80")));
final Diagnostic diagnostic =
        Diagnostic.builder(Severity.ERROR, Message.text("expected an integer"))
                .primary(unit.span(), null)
                .suggest(fix)
                .build();
final FixResult result = FixApplier.applyMachineApplicable(
        DiagnosticList.of(List.of(diagnostic)), sources);
final String fixed = result.texts().get(unit.id());
