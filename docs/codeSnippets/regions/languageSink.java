final Diagnostics diagnostics = TINY.newDiagnostics();
final Integer count = TINY.parse(
        unit, diagnostics, Cancellation.NONE, tokens -> new NodeCounter());
return count;
