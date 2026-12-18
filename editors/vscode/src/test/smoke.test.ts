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

import {
    ChildProcessWithoutNullStreams,
    spawn
} from 'node:child_process';
import {
    deepStrictEqual,
    equal,
    match,
    ok,
    rejects
} from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import * as path from 'node:path';
import { pathToFileURL } from 'node:url';
import { test } from 'node:test';
import type { TestContext } from 'node:test';

import {
    LANGUAGE_ID,
    SERVER_JAR_NAME,
    locateJar,
    locateJava,
    realEnvironment
} from '../server';

const ROOT = path.resolve(__dirname, '..', '..');
const MESSAGE_TIMEOUT_MILLIS = 30_000;

type JsonObject = Record<string, unknown>;

/** Bounded Content-Length JSON-RPC session with one owned server process. */
class Session {
    private readonly child: ChildProcessWithoutNullStreams;
    private readonly messages: JsonObject[] = [];
    private readonly waiters = new Set<() => void>();
    private output = Buffer.alloc(0);
    private stderr = '';
    private failure: Error | undefined;
    private closed: { readonly code: number | null; readonly signal: NodeJS.Signals | null } | undefined;

    /** Starts one language server process with piped standard streams. */
    constructor(command: string, args: readonly string[]) {
        this.child = spawn(command, [...args], {
            shell: false,
            stdio: 'pipe',
            windowsHide: true
        });
        this.child.stdout.on('data', (chunk: Buffer) => {
            this.output = Buffer.concat([this.output, chunk]);
            this.parseFrames();
        });
        this.child.stderr.setEncoding('utf8');
        this.child.stderr.on('data', (chunk: string) => {
            this.stderr += chunk;
        });
        this.child.on('error', (error: Error) => {
            this.fail(error);
        });
        this.child.on('close', (code, signal) => {
            this.closed = { code, signal };
        });
    }

    /** Writes one compact JSON-RPC message with Content-Length framing. */
    send(message: JsonObject): void {
        const body = Buffer.from(JSON.stringify(message), 'utf8');
        this.child.stdin.write(Buffer.from(`Content-Length: ${body.length}\r\n\r\n`, 'ascii'));
        this.child.stdin.write(body);
    }

    /** Waits at most 30 seconds for the first queued message accepted by the predicate. */
    async receive(predicate: (message: JsonObject) => boolean): Promise<JsonObject> {
        const deadline = Date.now() + MESSAGE_TIMEOUT_MILLIS;
        for (;;) {
            if (this.failure !== undefined) {
                throw this.failure;
            }
            const index = this.messages.findIndex(predicate);
            if (index >= 0) {
                return this.messages.splice(index, 1)[0];
            }
            const remaining = deadline - Date.now();
            if (remaining <= 0) {
                throw new Error(`Timed out waiting for a server message. stderr: ${this.stderr}`);
            }
            await this.waitForMessage(remaining);
        }
    }

    /** Closes server input after the protocol exit notification. */
    closeInput(): void {
        this.child.stdin.end();
    }

    /** Waits at most 30 seconds for the owned server process and its standard streams to close. */
    async exitCode(): Promise<number> {
        if (this.failure !== undefined) {
            throw this.processFailure(this.failure);
        }
        if (this.closed !== undefined) {
            return this.closedExitCode(this.closed.code, this.closed.signal);
        }
        return new Promise<number>((resolve, reject) => {
            let timer: NodeJS.Timeout | undefined;
            const finish = (): void => {
                if (timer !== undefined) {
                    clearTimeout(timer);
                }
                this.child.off('error', onError);
                this.child.off('close', onClose);
            };
            const onError = (error: Error): void => {
                finish();
                reject(this.processFailure(error));
            };
            const onClose = (code: number | null, signal: NodeJS.Signals | null): void => {
                finish();
                try {
                    resolve(this.closedExitCode(code, signal));
                } catch (error: unknown) {
                    reject(error);
                }
            };
            timer = setTimeout(() => {
                this.child.kill('SIGKILL');
                finish();
                reject(new Error(`Timed out waiting for the server to exit. stderr: ${this.stderr}`));
            }, MESSAGE_TIMEOUT_MILLIS);
            this.child.once('error', onError);
            this.child.once('close', onClose);
        });
    }

    /** Returns all standard error text observed so far. */
    stderrText(): string {
        return this.stderr;
    }

    /** Converts a closed child status to its successful numeric exit code or an actionable failure. */
    private closedExitCode(code: number | null, signal: NodeJS.Signals | null): number {
        if (code === null) {
            throw new Error(`Server ended with ${signal ?? 'an unknown signal'}. stderr: ${this.stderr}`);
        }
        return code;
    }

    /** Adds the captured standard error to a process startup or communication failure. */
    private processFailure(error: Error): Error {
        return new Error(`Server process failed: ${error.message}. stderr: ${this.stderr}`);
    }

    /** Kills only this session's child when a failed assertion leaves it alive. */
    killIfRunning(): void {
        if (this.child.exitCode === null && this.child.signalCode === null) {
            this.child.kill('SIGKILL');
        }
    }

    /** Decodes every complete frame currently buffered from stdout. */
    private parseFrames(): void {
        try {
            for (;;) {
                const marker = this.output.indexOf('\r\n\r\n');
                if (marker < 0) {
                    return;
                }
                const header = this.output.subarray(0, marker).toString('ascii');
                const lengthLine = header.split('\r\n').find((line) => {
                    return line.toLowerCase().startsWith('content-length:');
                });
                if (lengthLine === undefined) {
                    throw new Error(`Server frame has no Content-Length header: ${header}`);
                }
                const length = Number.parseInt(lengthLine.slice(lengthLine.indexOf(':') + 1).trim(), 10);
                if (!Number.isSafeInteger(length) || length < 0) {
                    throw new Error(`Server frame has an invalid Content-Length: ${lengthLine}`);
                }
                const bodyStart = marker + 4;
                const frameEnd = bodyStart + length;
                if (this.output.length < frameEnd) {
                    return;
                }
                const decoded = JSON.parse(this.output.subarray(bodyStart, frameEnd).toString('utf8')) as unknown;
                if (typeof decoded !== 'object' || decoded === null || Array.isArray(decoded)) {
                    throw new Error('Server frame body is not a JSON object.');
                }
                this.messages.push(decoded as JsonObject);
                this.output = this.output.subarray(frameEnd);
                this.notifyWaiters();
            }
        } catch (error: unknown) {
            this.fail(error instanceof Error ? error : new Error(String(error)));
        }
    }

    /** Completes when another message or process failure becomes observable. */
    private waitForMessage(timeoutMillis: number): Promise<void> {
        return new Promise<void>((resolve, reject) => {
            const wake = (): void => {
                clearTimeout(timer);
                this.waiters.delete(wake);
                resolve();
            };
            const timer = setTimeout(() => {
                this.waiters.delete(wake);
                reject(new Error(`Timed out waiting for a server message. stderr: ${this.stderr}`));
            }, timeoutMillis);
            this.waiters.add(wake);
        });
    }

    /** Records the first asynchronous session failure and wakes every receiver. */
    private fail(error: Error): void {
        this.failure ??= error;
        this.notifyWaiters();
    }

    /** Wakes receivers after the queue or failure state changes. */
    private notifyWaiters(): void {
        const waiters = [...this.waiters];
        this.waiters.clear();
        waiters.forEach((wake) => wake());
    }
}

/** Resolves the checkout server jar and the Java path used by extension activation. */
function serverCommand(context: TestContext): { readonly java: string; readonly jar: string } | undefined {
    const extensionEnvironment = realEnvironment(ROOT);
    const bundledJar = path.join(ROOT, 'out', 'server', SERVER_JAR_NAME);
    const environment = {
        ...extensionEnvironment,
        isFile: (file: string): boolean => file !== bundledJar && extensionEnvironment.isFile(file)
    };
    const settings = { javaHome: '', jar: '' };
    const jar = locateJar(settings, environment);
    if (!jar.ok) {
        unavailable(context, jar.message);
        return undefined;
    }
    const java = locateJava(settings, environment);
    if (!java.ok) {
        unavailable(context, java.message);
        return undefined;
    }
    context.diagnostic(`Server jar: ${jar.path} (${jar.source}).`);
    return { java: java.path, jar: jar.path };
}

/** Skips an optional smoke test or fails when the server is required. */
function unavailable(context: TestContext, message: string): void {
    if (process.env.AETHER_NODES_REQUIRE_SERVER === '1') {
        throw new Error(message);
    }
    context.skip(message);
}

/** Returns whether a message publishes the expected diagnostic for a document. */
function publishesCode(message: JsonObject, uri: string, code: string): boolean {
    if (message.method !== 'textDocument/publishDiagnostics') {
        return false;
    }
    const params = message.params;
    if (typeof params !== 'object' || params === null || Array.isArray(params)) {
        return false;
    }
    const object = params as JsonObject;
    if (object.uri !== uri || !Array.isArray(object.diagnostics)) {
        return false;
    }
    return object.diagnostics.some((diagnostic) => {
        return typeof diagnostic === 'object'
            && diagnostic !== null
            && !Array.isArray(diagnostic)
            && (diagnostic as JsonObject).code === code;
    });
}

test('reports a process start failure without waiting for an exit event', { timeout: 5_000 }, async () => {
    const session = new Session(path.join(ROOT, 'out', 'missing-java'), []);
    try {
        await rejects(session.exitCode(), /Server process failed: spawn .*ENOENT/);
    } finally {
        session.killIfRunning();
    }
});

test('waits for server standard error to close before returning its exit code', { timeout: 10_000 }, async () => {
    const expected = `${'x'.repeat(1_000_000)}complete`;
    const session = new Session(process.execPath, [
        '-e',
        "process.stderr.write('x'.repeat(1000000) + 'complete');"
    ]);
    try {
        equal(await session.exitCode(), 0);
        equal(session.stderrText(), expected);
    } finally {
        session.killIfRunning();
    }
});

test('initialize, diagnostics, shutdown, and exit use the real server contract', {
    timeout: 120_000
}, async (context) => {
    const command = serverCommand(context);
    if (command === undefined) {
        return;
    }
    const session = new Session(command.java, ['-jar', command.jar, '--stdio']);
    try {
        session.send({
            jsonrpc: '2.0',
            id: 1,
            method: 'initialize',
            params: {
                processId: process.pid,
                rootUri: null,
                capabilities: {}
            }
        });
        const initialize = await session.receive((message) => message.id === 1 && message.method === undefined);
        const result = initialize.result as JsonObject;
        const capabilities = result.capabilities as JsonObject;
        const sync = capabilities.textDocumentSync as JsonObject;
        const semanticTokens = capabilities.semanticTokensProvider as JsonObject;
        const legend = semanticTokens.legend as JsonObject;
        const tokenTypes = legend.tokenTypes as unknown[];

        equal(capabilities.positionEncoding, 'utf-16');
        equal(sync.change, 2);
        equal(sync.openClose, true);
        equal(capabilities.hoverProvider, true);
        equal(capabilities.definitionProvider, true);
        equal(capabilities.documentSymbolProvider, true);
        equal(capabilities.documentFormattingProvider, true);
        equal(capabilities.foldingRangeProvider, true);
        deepStrictEqual(result.serverInfo, { name: 'conf-ls', version: '0.1.0' });
        ['macro', 'property', 'string', 'comment'].forEach((tokenType) => {
            ok(tokenTypes.includes(tokenType), tokenType);
        });

        session.send({ jsonrpc: '2.0', method: 'initialized', params: {} });
        const defaultsPath = path.join(ROOT, 'sample', 'defaults.conf');
        const appPath = path.join(ROOT, 'sample', 'app.conf');
        for (const file of [defaultsPath, appPath]) {
            session.send({
                jsonrpc: '2.0',
                method: 'textDocument/didOpen',
                params: {
                    textDocument: {
                        uri: pathToFileURL(file).href,
                        languageId: LANGUAGE_ID,
                        version: 1,
                        text: readFileSync(file, 'utf8')
                    }
                }
            });
        }

        const appUri = pathToFileURL(appPath).href;
        const publication = await session.receive((message) => publishesCode(message, appUri, 'AN1040'));
        const params = publication.params as JsonObject;
        const diagnostics = params.diagnostics as JsonObject[];
        equal(diagnostics.length, 1);
        const diagnostic = diagnostics[0];
        deepStrictEqual({
            code: diagnostic.code,
            range: diagnostic.range,
            severity: diagnostic.severity,
            source: diagnostic.source,
            message: diagnostic.message
        }, {
            code: 'AN1040',
            range: {
                start: { line: 4, character: 0 },
                end: { line: 4, character: 4 }
            },
            severity: 1,
            source: 'Aether Nodes',
            message: 'unknown key `hots` in `server`'
        });

        session.send({ jsonrpc: '2.0', id: 2, method: 'shutdown', params: null });
        const shutdown = await session.receive((message) => message.id === 2 && message.method === undefined);
        equal(shutdown.result, null);
        session.send({ jsonrpc: '2.0', method: 'exit', params: null });
        session.closeInput();
        equal(await session.exitCode(), 0);
    } finally {
        session.killIfRunning();
    }
});

test('unknown server arguments fail with the launcher diagnostic and usage', {
    timeout: 120_000
}, async (context) => {
    const command = serverCommand(context);
    if (command === undefined) {
        return;
    }
    const session = new Session(command.java, ['-jar', command.jar, '--bogus']);
    try {
        equal(await session.exitCode(), 2);
        const stderr = session.stderrText();
        ok(stderr.includes('AN0977'));
        match(stderr, /usage: \[--stdio \| --socket=<port>/);
    } finally {
        session.killIfRunning();
    }
});
