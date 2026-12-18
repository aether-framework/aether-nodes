final FormatResult result = LineConfigFormatter.formatter()
        .format(LineConfigFormatter.reparse("a   =   1\nb = 2\n"));
return result.edits().stream()
        .map(edit -> edit.span().start() + ".." + edit.span().end()
                + " -> \"" + edit.replacement().replace("\n", "\\n") + "\"")
        .collect(Collectors.joining("\n"));
