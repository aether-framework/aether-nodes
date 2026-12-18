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
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.json.rpc.RpcError;
import de.splatgames.aether.nodes.json.rpc.RpcErrorCodes;
import de.splatgames.aether.nodes.json.rpc.RpcException;
import de.splatgames.aether.nodes.json.rpc.endpoint.IncomingRequest;
import de.splatgames.aether.nodes.json.rpc.endpoint.RpcWork;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.TypedRequestHandler;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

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
     * Creates one immutable typed route.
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
        this.method = Objects.requireNonNull(method, "method");
        this.paramsCodec = Objects.requireNonNull(paramsCodec, "paramsCodec");
        this.resultCodec = Objects.requireNonNull(resultCodec, "resultCodec");
        this.handler = Objects.requireNonNull(handler, "handler");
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
        final RequestScope scope = session.newScope();
        return RpcWork.async(peer -> this.run(request, scope, peer, session));
    }

    /**
     * Runs a typed handler under linked cancellation and maps every failure.
     *
     * <p>A {@code de.splatgames.aether.nodes.json.codec.JsonDecodeException} from the handler or result codec occurs
     * after request parameter decoding and is therefore an internal handler failure, not invalid parameters.
     *
     * @param request incoming request
     * @param scope captured request scope
     * @param peer endpoint cancellation token
     * @param session owning session
     * @return encoded result or JSON null
     * @throws RpcException if decoding or handler execution maps to a protocol error
     */
    @NotNull
    private JsonValue run(@NotNull final IncomingRequest request,
                          @NotNull final RequestScope scope,
                          @NotNull final Cancellation peer,
                          @NotNull final ServerSession session) {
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
            final R value = this.handler.handle(params, scope.withCancellation(source.token()));
            if (value == null) {
                return JsonNull.INSTANCE;
            }
            return Objects.requireNonNull(this.resultCodec.encode(value), "result codec returned null");
        } catch (final RpcException failure) {
            throw failure;
        } catch (final VirtualMachineError failure) {
            throw failure;
        } catch (final QueryCancelledException failure) {
            if (failure.reason() == CancelReason.NEW_REVISION) {
                throw new RpcException(RpcErrorCodes.CONTENT_MODIFIED, "content modified");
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
        failure.printStackTrace(System.err);
        return new RpcException(RpcError.of(RpcErrorCodes.INTERNAL_ERROR,
                "request " + this.method + " failed"), failure);
    }
}
