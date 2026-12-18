final ClassOracle project = ClassOracle.fromClassBytes(compiled::get);
final ClassInfo api = project.lookup("com/example/Api");
// api.status()             -> LookupStatus.PRESENT
// api.typeParameterCount() -> 1
