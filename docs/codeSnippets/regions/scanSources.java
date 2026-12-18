final ScanResult result = InputScanner.extensions(".calc")
        .scan(List.of(Path.of("src")), workingDirectory);
if (result.hasErrors()) {
    return List.of(result.diagnostics().all().stream()
            .filter(diagnostic -> diagnostic.severity().isError())
            .findFirst()
            .orElseThrow()
            .message().toPlainString());
}
return result.units().stream()
        .map(ScannedUnit::id)
        .map(id -> id.toWire())
        .toList();
