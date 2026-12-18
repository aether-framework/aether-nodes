final JarOptions options = JarOptions.reproducible(environment)
        .withManifestAttribute("Main-Class", "demo.Main");
try (OutputTarget target = OutputTarget.jar(jar, options);
        OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
    transaction.write(OutputPath.of("demo/Main.class"), new byte[]{0, 1, 2, 3});
    transaction.kind(OutputPath.of("demo/Main.class"), OutputKind.CLASS);
    final CommitReport commit = transaction.commit();
    if (!commit.isSuccess()) {
        return commit.problems().all().getFirst().message().toPlainString();
    }
    final CleanupReport cleanup = target.finish();
    if (!cleanup.problems().isEmpty()) {
        return cleanup.problems().all().getFirst().message().toPlainString();
    }
}
return Long.toString(Files.size(jar));
