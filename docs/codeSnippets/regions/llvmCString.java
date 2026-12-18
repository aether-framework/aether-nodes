final String greeting = "@greeting = private unnamed_addr constant "
        + LlvmIrLiterals.cString("Hi \"you\"\n", true);
final String local = LlvmIrLiterals.identifier('%', "my var");
final String value = LlvmIrLiterals.floatingHex(0.1f);
return String.join("\n", greeting, local, value);
