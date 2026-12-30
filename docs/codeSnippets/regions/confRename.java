@Nullable
@Override
public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
    final ConfMacros.Mention macro = ConfMacros.at(context, offset);
    return macro == null ? null : RenameTarget.of(macro.place().range());
}

@NotNull
@Override
public RenameResult rename(@NotNull final FeatureContext context,
                           @NotNull final RenameTarget target,
                           @NotNull final String newName) {
    if (!ConfMacros.isName(newName)) {
        return RenameRefusal.of("`" + newName + "` is not a macro name");
    }
    final String oldName = target.placeholder();
    final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
    for (final ConfMacros.Mention macro : ConfMacros.inConnectedFiles(context)) {
        if (macro.name().equals(newName)) {
            return RenameRefusal.of("the macro `" + newName + "` is already used")
                    .withPlace(macro.place());
        }
        if (macro.name().equals(oldName)) {
            edit.replace(macro.place().file(), macro.place().range(), newName);
        }
    }
    return RenameResult.of(edit.build());
}
