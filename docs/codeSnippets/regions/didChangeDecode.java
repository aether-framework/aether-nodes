final LspDidChangeParams params = LspDidChangeParams.CODEC.decode(Json.parse("""
        {"textDocument":{"uri":"file:///main.lang","version":4},
         "contentChanges":[{"text":"let answer = 42;"}]}
        """));
return params.textDocument().version() + ":" + params.contentChanges().getFirst().text();
