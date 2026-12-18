final ExecResult result = Exec.run(Command.of(program, "-version"));
if (!result.succeeded()) {
    return result.diagnostics().getFirst().message().toPlainString();
}
return result.stderr().utf8().lines().findFirst().orElse("");
