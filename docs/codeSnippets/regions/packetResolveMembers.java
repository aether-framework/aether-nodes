final Map<Layout, List<FieldType>> fields = new LinkedHashMap<>();
for (final Layout layout : layouts) {
    final Scope<Field> members = Scope.root();
    final List<FieldType> resolved = new ArrayList<>();
    for (final Field field : layout.fields()) {
        context.checkCancelled();
        final Declared<Field> declared = members.declare(field);
        if (declared instanceof Declared.Duplicate<Field> duplicate) {
            ResolutionDiagnostics.duplicate(
                    diagnostics,
                    duplicate.rejected().nameSpan(),
                    duplicate.existing().nameSpan(),
                    duplicate.rejected().name());
        }
        validateFieldName(diagnostics, field);
        resolved.add(resolveField(diagnostics, types, field));
    }
    members.freeze();
    validateRecordComponentSlots(diagnostics, layout, resolved);
    fields.putIfAbsent(layout, List.copyOf(resolved));
}
return new Typed(layouts, fields);
