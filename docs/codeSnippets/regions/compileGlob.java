final GlobResult result = Glob.compile(pattern, GlobOptions.defaults());
if (result.isValid()) {
    return Boolean.toString(result.glob().matches("src/a/Main.calc"));
}
return result.problem().message().toPlainString();
