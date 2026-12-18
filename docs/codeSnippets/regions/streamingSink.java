final List<String> messages = new ArrayList<>();
final Diagnostics diagnostics = Diagnostics.builder()
        .sink(diagnostic -> messages.add(diagnostic.message().toPlainString()))
        .retain(false)
        .build();
diagnostics.error("missing input");
diagnostics.finish();
return messages;
