final int end = Math.min(length, context.source("main").length());
context.diagnostics().emit(Diagnostic.error(
        context.source("main").span(0, end), "invalid input"));
return context.fail();
