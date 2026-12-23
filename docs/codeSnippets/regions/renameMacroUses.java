return switch (feasibility) {
    case RenameFeasibility.Allowed allowed -> {
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final Span use : allowed.edits()) {
            final FileRange place = context.locate(use);
            if (place == null) {
                yield RenameRefusal.of("a use of this name is in no file");
            }
            edit.replace(place.file(), place.range(), newName);
        }
        yield RenameResult.of(edit.build());
    }
    case RenameFeasibility.Rejected rejected -> RenameRefusal.of(rejected.macroName() == null
            ? "a use of this name comes out of a macro"
            : "a use of this name comes out of the macro `" + rejected.macroName() + "`");
};
