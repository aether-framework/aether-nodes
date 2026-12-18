final CancellationSource server = CancellationSource.create();
final List<String> events = new ArrayList<>();
final List<String> result;
try (CancellationSource request = CancellationSource.linkedTo(server.token())) {
    request.onCancel(() -> events.add("request cancelled"));
    server.cancel();
    events.add(String.valueOf(request.isCancelled()));
    result = List.copyOf(events);
}
return result;
