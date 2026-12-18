final LineFormat format = LineFormat.plain();
final SourceUnit unit = SourceUnit.standalone(
        SourceText.of("generated.conf", "value\n".repeat(1_024)));
final Diagnostics diagnostics = Diagnostics.create();
final boolean requested;
final LineReadResult result;
try (CancellationSource source = CancellationSource.create()) {
    requested = source.cancel();
    result = format.readAll(unit, diagnostics, source.token());
}
final int completed = result.lines().size();
final boolean complete = result.isComplete();
// requested -> true
// completed -> 1023
// complete  -> false
