final PresumedNames.Builder names = PresumedNames.builder();
final String key = names.register(guest);
final String text = "#line 1 \"" + key + "\"\nint main(void) { return missing; }\n";
final CUnit unit = new CUnit("program.c", text, names.build(), sources, null);
return CBuild.detect().object(unit, output).diagnostics();
