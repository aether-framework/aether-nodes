final CancellationSource user = CancellationSource.create();
final CancellationSource shutdown = CancellationSource.create();
final Cancellation cancellation = Cancellation.anyOf(user.token(), shutdown.token());
int processed = 0;
try {
    for (int item = 0; item < 10; item++) {
        cancellation.checkCancelled();
        processed++;
        if (processed == 4) {
            user.cancel();
        }
    }
} catch (final CancelledException ignored) {
    // The API boundary represents cancellation in its result.
}
return processed;
