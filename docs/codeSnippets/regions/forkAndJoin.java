final Diagnostics first = diagnostics.fork();
final Diagnostics second = diagnostics.fork();
first.error("first worker failed");
second.error("second worker failed");
diagnostics.join(second);
diagnostics.join(first);
return diagnostics.finish().all().stream()
        .map(diagnostic -> diagnostic.message().toPlainString())
        .toList();
