/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.TypedRequestHandler;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Adapts one typed request route to snapshot capture, deadline cancellation and protocol error mapping.
 *
 * @param <P> decoded parameter type
 * @param <R> encoded result type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypedRoute<P, R> {

    /**
     * Exact request method.
     */
    @NotNull
    private final String method;

    /**
     * Parameter decoder.
     */
    @NotNull
    private final JsonCodec<P> paramsCodec;

    /**
     * Result encoder.
     */
    @NotNull
    private final JsonCodec<R> resultCodec;

    /**
     * User handler.
     */
    @NotNull
    private final TypedRequestHandler<P, R> handler;

    /**
     * Which changes of the workspace let the handler run again.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Repetition repetition;

    /**
     * Receives a result that was sent to the client, or {@code null} when nothing follows.
     *
     * @since 0.2.0
     */
    @Nullable
    private final Consumer<? super R> followUp;

    /**
     * Creates one immutable typed route whose handler runs once for each request.
     *
     * <p>This is the route for the handler of a server's own request, which may have effects that must not happen
     * twice.
     *
     * @param method exact request method
     * @param paramsCodec parameter codec
     * @param resultCodec result codec
     * @param handler user handler
     * @throws NullPointerException if an argument is {@code null}
     */
    public TypedRoute(@NotNull final String method,
                      @NotNull final JsonCodec<P> paramsCodec,
                      @NotNull final JsonCodec<R> resultCodec,
                      @NotNull final TypedRequestHandler<P, R> handler) {
        this(method, paramsCodec, resultCodec, handler, Repetition.NEVER, null);
    }

    /**
     * Stores the complete route.
     *
     * @param method exact request method
     * @param paramsCodec parameter codec
     * @param resultCodec result codec
     * @param handler user handler
     * @param repetition which changes of the workspace let the handler run again
     * @param followUp receives a result that was sent, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    private TypedRoute(@NotNull final String method,
                       @NotNull final JsonCodec<P> paramsCodec,
                       @NotNull final JsonCodec<R> resultCodec,
                       @NotNull final TypedRequestHandler<P, R> handler,
                       @NotNull final Repetition repetition,
                       @Nullable final Consumer<? super R> followUp) {
        this.method = Objects.requireNonNull(method, "method");
        this.paramsCodec = Objects.requireNonNull(paramsCodec, "paramsCodec");
        this.resultCodec = Objects.requireNonNull(resultCodec, "resultCodec");
        this.handler = Objects.requireNonNull(handler, "handler");
        this.repetition = Objects.requireNonNull(repetition, "repetition");
        this.followUp = followUp;
    }

    /**
     * Creates one immutable typed route whose handler only reads the workspace.
     *
     * <p>A request that names its document in {@code textDocument.uri} runs again when a change that leaves this
     * document alone cancels it. Without such a document nothing tells whether the request still means the same text,
     * so it runs once.
     *
     * @param <P> decoded parameter type
     * @param <R> encoded result type
     * @param method exact request method
     * @param paramsCodec parameter codec
     * @param resultCodec result codec
     * @param handler handler without side effects
     * @return repeatable route
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static <P, R> TypedRoute<P, R> repeatable(@NotNull final String method,
                                              @NotNull final JsonCodec<P> paramsCodec,
                                              @NotNull final JsonCodec<R> resultCodec,
                                              @NotNull final TypedRequestHandler<P, R> handler) {
        return new TypedRoute<>(method, paramsCodec, resultCodec, handler, Repetition.AFTER_OTHER_CHANGES, null);
    }

    /**
     * Creates one immutable typed route whose handler runs again after every change that cancels it.
     *
     * <p>This is the route for a request that names what it is about by a key and not by a place in a text, so that
     * its parameters mean the same in the new revision, also when its own document changed.
     *
     * @param <P> decoded parameter type
     * @param <R> encoded result type
     * @param method exact request method
     * @param paramsCodec parameter codec
     * @param resultCodec result codec
     * @param handler handler without side effects that reads the current text
     * @return repeatable route
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static <P, R> TypedRoute<P, R> repeatableAfterEdits(@NotNull final String method,
                                                        @NotNull final JsonCodec<P> paramsCodec,
                                                        @NotNull final JsonCodec<R> resultCodec,
                                                        @NotNull final TypedRequestHandler<P, R> handler) {
        return new TypedRoute<>(method, paramsCodec, resultCodec, handler, Repetition.AFTER_EVERY_CHANGE, null);
    }

    /**
     * Returns the same route with an action that runs after a result was sent.
     *
     * <p>A message of the action reaches the client behind the answer. An error, a cancelled request and a missing
     * result have no such action.
     *
     * @param action receives the result; it does not block
     * @return route with this action
     * @throws NullPointerException if {@code action} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @CheckReturnValue
    TypedRoute<P, R> withFollowUp(@NotNull final Consumer<? super R> action) {
        return new TypedRoute<>(this.method, this.paramsCodec, this.resultCodec, this.handler, this.repetition,
                Objects.requireNonNull(action, "action"));
    }

    /**
     * Returns the exact route method.
     *
     * @return request method
     */
    @NotNull
    public String method() {
        return this.method;
    }

    /**
     * Captures a request scope on the dispatcher and creates asynchronous work.
     *
     * @param request incoming request
     * @param session owning server session
     * @return asynchronous endpoint work
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public RpcWork dispatch(@NotNull final IncomingRequest request, @NotNull final ServerSession session) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(session, "session");
        final WorkspaceRevisions.Revision revision = session.revisions().capture(session::newScope);
        final Consumer<? super R> next = this.followUp;
        if (next == null) {
            return RpcWork.async(peer -> this.run(request, revision, peer, session, null));
        }
        final AtomicReference<R> answer = new AtomicReference<>();
        return RpcWork.async(peer -> this.run(request, revision, peer, session, answer)).withFollowUp(() -> {
            final R value = answer.get();
            if (value != null) {
                next.accept(value);
            }
        });
    }

    /**
     * Runs a typed handler under linked cancellation and maps every failure.
     *
     * <p>A {@code de.splatgames.aether.nodes.json.codec.JsonDecodeException} from the handler or result codec occurs
     * after request parameter decoding and is therefore an internal handler failure, not invalid parameters.
     *
     * @param request incoming request
     * @param revision captured request scope and its place in the history
     * @param peer endpoint cancellation token
     * @param session owning session
     * @param answer receives a present result before it is encoded, or {@code null} when nobody needs it
     * @return encoded result or JSON null
     * @throws RpcException if decoding or handler execution maps to a protocol error
     */
    @NotNull
    private JsonValue run(@NotNull final IncomingRequest request,
                          @NotNull final WorkspaceRevisions.Revision revision,
                          @NotNull final Cancellation peer,
                          @NotNull final ServerSession session,
                          @Nullable final AtomicReference<R> answer) {
        final AtomicBoolean deadlineHit = new AtomicBoolean();
        ScheduledFuture<?> scheduled = null;
        try (CancellationSource source = CancellationSource.linkedTo(peer)) {
            final Duration deadline = session.requestDeadline();
            if (deadline != null) {
                scheduled = session.timer().schedule(() -> {
                    deadlineHit.set(true);
                    source.cancel();
                }, deadline);
            }
            final P params = request.params(this.paramsCodec);
            final VfsPath document = this.repetition == Repetition.AFTER_OTHER_CHANGES ? document(request) : null;
            final R value = this.handle(params, document, revision, source, session);
            if (value == null) {
                return JsonNull.INSTANCE;
            }
            if (answer != null) {
                answer.set(value);
            }
            return Objects.requireNonNull(this.resultCodec.encode(value), "result codec returned null");
        } catch (final RpcException failure) {
            throw failure;
        } catch (final VirtualMachineError failure) {
            throw failure;
        } catch (final QueryCancelledException failure) {
            if (failure.reason() == CancelReason.NEW_REVISION) {
                throw contentModified();
            }
            if (failure.reason() == CancelReason.CLOSED) {
                throw new RpcException(RpcErrorCodes.REQUEST_CANCELLED,
                        "the language server is shutting down");
            }
            throw this.mapCancellation(failure, peer, deadlineHit.get(), session);
        } catch (final CancelledException failure) {
            throw this.mapCancellation(failure, peer, deadlineHit.get(), session);
        } catch (final Throwable failure) {
            throw this.internalFailure(failure, session);
        } finally {
            if (scheduled != null) {
                scheduled.cancel(false);
            }
        }
    }

    /**
     * Calls the handler, and calls it again on the new revision after the changes that the route permits.
     *
     * <p>Each run sees one revision from start to end, which is the newest one at its start. Between two runs the
     * request holds no work permit, so waiting requests keep no other request from working. The deadline and the
     * cancellation of the client cover all runs and the waits between them. When the last repetition is cancelled too,
     * the session asks the client to ask again later, as far as the protocol allows that.
     *
     * @param params decoded parameters
     * @param document document whose changes end the request, or {@code null} when it has none
     * @param accepted revision in which the request was accepted
     * @param request cancellation of the request
     * @param session owning session
     * @return handler result
     * @throws RpcException if the document changed before a run
     * @throws QueryCancelledException if the change permits no repetition or every repetition was cancelled as well
     * @throws CancelledException if the request is cancelled
     * @throws Exception if the handler fails
     * @since 0.2.0
     */
    @Nullable
    private R handle(@NotNull final P params,
                     @Nullable final VfsPath document,
                     @NotNull final WorkspaceRevisions.Revision accepted,
                     @NotNull final CancellationSource request,
                     @NotNull final ServerSession session) throws Exception {
        if (document == null && this.repetition != Repetition.AFTER_EVERY_CHANGE) {
            return this.handler.handle(params, accepted.scope().withCancellation(request.token()));
        }
        WorkspaceRevisions.Revision known = accepted;
        for (int repetitions = 0; ; repetitions++) {
            final WorkspaceRevisions.Revision revision = newest(known, document, request, session);
            try {
                return this.handler.handle(params, revision.scope().withCancellation(request.token()));
            } catch (final QueryCancelledException failure) {
                if (failure.reason() != CancelReason.NEW_REVISION) {
                    throw failure;
                }
                request.token().checkCancelled();
                if (repetitions == WorkspaceRevisions.MAX_REPETITIONS) {
                    session.refreshAfterPause(this.method);
                    throw failure;
                }
                known = session.endpoint().waitWithoutPermit(true, request.token(), () -> {
                    final WorkspaceRevisions.Revision next = session.revisions().after(revision, document, request);
                    if (next == null) {
                        throw failure;
                    }
                    return next;
                });
            }
        }
    }

    /**
     * Finds the revision for a run that starts now.
     *
     * <p>A run that starts during a change, or on a revision that a change has replaced, is cancelled before it does
     * any work. The request therefore waits for the end of a change first. It gives its work permit back meanwhile and
     * keeps its place among the waiting requests.
     *
     * @param known revision that the request waited with
     * @param document document the request is about, or {@code null} when the request means the same after every change
     * @param request cancellation of the request
     * @param session owning session
     * @return newest revision
     * @throws RpcException if the document itself changed
     * @throws CancelledException if the request is cancelled
     * @throws Exception if the thread is interrupted
     * @since 0.2.0
     */
    @NotNull
    private static WorkspaceRevisions.Revision newest(@NotNull final WorkspaceRevisions.Revision known,
                                                      @Nullable final VfsPath document,
                                                      @NotNull final CancellationSource request,
                                                      @NotNull final ServerSession session) throws Exception {
        final WorkspaceRevisions revisions = session.revisions();
        WorkspaceRevisions.Revision newest = revisions.newest(known, document);
        while (newest != null && revisions.isOutdated(newest)) {
            session.endpoint().waitWithoutPermit(false, request.token(), () -> {
                revisions.awaitChange(request);
                return true;
            });
            newest = revisions.newest(newest, document);
        }
        if (newest == null) {
            throw contentModified();
        }
        return newest;
    }

    /**
     * Creates the answer to a request whose text has changed.
     *
     * @return protocol exception
     * @since 0.2.0
     */
    @NotNull
    private static RpcException contentModified() {
        return new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
    }

    /**
     * Reads the document a request is about.
     *
     * @param request incoming request
     * @return path of {@code textDocument.uri}, or {@code null} when it is missing or invalid
     * @since 0.2.0
     */
    @Nullable
    private static VfsPath document(@NotNull final IncomingRequest request) {
        if (request.params() instanceof JsonObject params
                && params.find("textDocument") instanceof JsonObject document
                && document.find("uri") instanceof JsonString uri) {
            try {
                return DocumentUris.toPath(uri.value());
            } catch (final IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * Maps a cancellation signal only when an observable cancellation source explains it.
     *
     * @param failure cancellation signal
     * @param peer endpoint cancellation
     * @param deadlineHit whether this route's timer fired
     * @param session owning session
     * @return mapped protocol exception
     */
    @NotNull
    private RpcException mapCancellation(@NotNull final CancelledException failure,
                                         @NotNull final Cancellation peer,
                                         final boolean deadlineHit,
                                         @NotNull final ServerSession session) {
        if (peer.isCancelled()) {
            return new RpcException(RpcErrorCodes.REQUEST_CANCELLED, "request cancelled");
        }
        if (deadlineHit) {
            final Duration deadline = Objects.requireNonNull(session.requestDeadline(), "requestDeadline");
            final String formatted = ClientChannel.formatDuration(deadline);
            session.channel().report(LspCodes.REQUEST_DEADLINE,
                    Arg.code("method", this.method), Arg.text("deadline", formatted));
            return new RpcException(RpcErrorCodes.REQUEST_FAILED,
                    "request " + this.method + " exceeded the deadline of " + formatted);
        }
        return this.internalFailure(failure, session);
    }

    /**
     * Reports an unexpected failure and creates the internal-error response signal.
     *
     * @param failure unexpected failure
     * @param session owning session
     * @return internal-error protocol exception
     */
    @NotNull
    private RpcException internalFailure(@NotNull final Throwable failure, @NotNull final ServerSession session) {
        session.channel().report(LspCodes.REQUEST_FAILED,
                Arg.code("method", this.method), Arg.text("exception", ClientChannel.exceptionText(failure)));
        FailureLog.requestFailed(System.err, this.method, failure);
        return new RpcException(RpcError.of(RpcErrorCodes.INTERNAL_ERROR,
                "request " + this.method + " failed"), failure);
    }

    /**
     * Names the changes after which a cancelled handler runs again.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Repetition {

        /**
         * The handler runs once.
         */
        NEVER,

        /**
         * The handler runs again unless the document that the request names has changed.
         */
        AFTER_OTHER_CHANGES,

        /**
         * The handler runs again after a change of any document.
         */
        AFTER_EVERY_CHANGE
    }
}
