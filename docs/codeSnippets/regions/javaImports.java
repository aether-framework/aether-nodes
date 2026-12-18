final JavaImports imports = JavaImports.forPackage("com.example.generated");
imports.reserve("Packet");
final String list = imports.reference(ClassDesc.of("java.util.List"));
final String awtList = imports.reference(ClassDesc.of("java.awt.List"));
final String entry = imports.reference(ClassDesc.of("java.util.Map"), List.of("Entry"));
final String packet = imports.reference(ClassDesc.of("com.example.api.Packet"));
final String text = imports.reference(ClassDesc.of("java.lang.String"));
return String.join("\n", imports.declarations()) + "\n"
        + String.join(" ", list, awtList, entry, packet, text);
