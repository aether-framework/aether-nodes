final String type = JavaNames.identifier(layout.name().text());
final List<FieldType> fieldTypes = resolved.fields().get(layout);
out.newline();
try (final var _ = out.mapped(layout.nameSpan(), layout.name().text())) {
    out.line("public record " + type + "(" + components(layout, fieldTypes) + ") {");
}
out.indent();
if (layout.packet()) {
    out.line("public static final int ID = " + JavaLiterals.intLiteral(layout.packetId()) + ";");
}
out.line("public static final int FIXED_SIZE = " + resolved.sizes().get(layout) + ";");
