return JsonWriter.compact()
        .beginObject()
        .name("method").value("textDocument/didOpen")
        .name("params").beginObject()
        .name("version").value(1)
        .endObject()
        .endObject()
        .toJson();
