final CodeRegistry registry = CodeRegistry.builder()
        .addEnum(ConfigCodes.class)
        .build();
final DiagnosticCode found = registry.find("mc2004");
return found + " " + registry.lints("configuration");
