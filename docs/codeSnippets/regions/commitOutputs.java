try (OutputTarget target = OutputTarget.directory(out);
        OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
    final OutputPath path = OutputPath.of("main.txt");
    transaction.writeString(path, "compiled\n");
    transaction.kind(path, OutputKind.OTHER);
    final CommitReport report = transaction.commit();
    if (!report.isSuccess()) {
        return List.of(report.problems().all().getFirst().message().toPlainString());
    }
    target.finish();
    return report.written().stream().map(OutputPath::value).toList();
}
