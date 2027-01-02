// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The passkey ceremonies: what they send where, and that a sign-in leads only to a page of this server.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test, vi } from "vitest";
import { confirmWithPasskey, passkeyErrorKey, type PasskeyPaths, registerPasskey, type Send, signInWithPasskey } from "../src/core/passkey.js";

veridgerKind("CLI");

const bytes = new Uint8Array([1, 2, 3]).buffer;
const PATHS: PasskeyPaths = { options: "/ceremony/options", verify: "/ceremony/verify" };
const send: Send = (path, init) => fetch(path, init);

const signing = {
  id: "key",
  rawId: bytes,
  type: "public-key",
  authenticatorAttachment: null,
  getClientExtensionResults: () => ({}),
  response: { authenticatorData: bytes, clientDataJSON: bytes, signature: bytes, userHandle: null },
};

/** The requests of a ceremony, answered in order. */
function answering(...answers: Response[]) {
  const sent: { path: string; method: string | undefined; body: unknown }[] = [];
  const record: Send = (path, init) => {
    sent.push({ path, method: init.method, body: typeof init.body === "string" ? JSON.parse(init.body) : init.body });
    return Promise.resolve(answers[sent.length - 1]!);
  };
  return { sent, record };
}

const browserWith = (credentials: object) => Object.defineProperty(navigator, "credentials", { configurable: true, value: credentials });

/** A server that accepts the passkey and names `redirectUrl`, and a browser that signs with it. */
function accepting(redirectUrl: string) {
  vi.spyOn(globalThis, "fetch").mockImplementation((path) =>
    Promise.resolve(Response.json(String(path).endsWith("/options") ? { challenge: "AQID" } : { authenticated: true, redirectUrl })),
  );
  browserWith({ get: () => Promise.resolve(signing) });
}

afterEach(() => {
  vi.restoreAllMocks();
  Reflect.deleteProperty(navigator, "credentials");
});

// TODO-CASE a passkey sign-in opens the page asked for before it when that is of this origin, with or without the origin, and the start page otherwise
test(
  "a passkey sign-in opens the page asked for before it when that is of this origin, with or without the origin, and the start page otherwise",
  async () => {
    const cases: [string, string][] = [
      ["/issues?project=STUDIO", `${location.origin}/issues?project=STUDIO`],
      [`${location.origin}/tasks`, `${location.origin}/tasks`],
      ["https://elsewhere.example/tasks", "/"],
      ["//elsewhere.example/tasks", "/"],
    ];
    for (const [given, opened] of cases) {
      accepting(given);
      expect(await signInWithPasskey(PATHS, send), given).toBe(opened);
    }
  },
);

// TODO-CASE an address from the server is followed only on this origin: an empty one, a backslash form and another scheme lead nowhere else
test(
  "an address from the server is followed only on this origin: an empty one, a backslash form and another scheme lead nowhere else",
  async () => {
    accepting("");
    await expect(signInWithPasskey(PATHS, send)).rejects.toThrow("the passkey was not accepted");
    for (const given of ["\\\\elsewhere.example/x", "/\\elsewhere.example/x", "javascript:alert(1)"]) {
      accepting(given);
      expect(await signInWithPasskey(PATHS, send), given).toBe("/");
    }
  },
);

// TODO-CASE a confirmation posts to the paths it is given and leaves the results of the extensions out of the answer
test("a confirmation posts to the paths it is given and leaves the results of the extensions out of the answer", async () => {
  browserWith({ get: () => Promise.resolve(signing) });
  const { sent, record } = answering(Response.json({ challenge: "AQID" }), Response.json({ verified: true }));

  await confirmWithPasskey(PATHS, record);

  expect(sent.map(({ path, method }) => [method, path])).toEqual([
    ["POST", "/ceremony/options"],
    ["POST", "/ceremony/verify"],
  ]);
  expect(sent[1]!.body).toEqual({
    id: "key",
    rawId: "AQID",
    response: { authenticatorData: "AQID", clientDataJSON: "AQID", signature: "AQID" },
    credType: "public-key",
    authenticatorAttachment: null,
  });
});

// TODO-CASE a registration sends the new key under the name that the person gave it
test("a registration sends the new key under the name that the person gave it", async () => {
  browserWith({
    create: () =>
      Promise.resolve({ ...signing, response: { attestationObject: bytes, clientDataJSON: bytes, getTransports: () => ["internal"] } }),
  });
  const { sent, record } = answering(Response.json({ challenge: "AQID", user: { id: "AQID" } }), Response.json({ success: true }));

  await registerPasskey(PATHS, record, "laptop");

  expect(sent.map(({ path }) => path)).toEqual(["/ceremony/options", "/ceremony/verify"]);
  expect(sent[1]!.body).toMatchObject({
    publicKey: { label: "laptop", credential: { id: "key", rawId: "AQID", response: { attestationObject: "AQID", transports: ["internal"] } } },
  });
});

// TODO-CASE why a ceremony did not end is told by a text of its own: cancelled, not recognised, forbidden or failed
test("why a ceremony did not end is told by a text of its own: cancelled, not recognised, forbidden or failed", async () => {
  const failureOf = (status: number) => signInWithPasskey(PATHS, answering(new Response(null, { status })).record).catch(passkeyErrorKey);

  expect(await failureOf(401)).toBe("passkey.unauthorized");
  expect(await failureOf(403)).toBe("passkey.forbidden");
  expect(await failureOf(500)).toBe("passkey.failed");
  expect(passkeyErrorKey(new DOMException("no", "NotAllowedError"))).toBe("passkey.cancelled");
  expect(passkeyErrorKey(new DOMException("no", "AbortError"))).toBe("passkey.cancelled");
  await expect(confirmOutcome(false)).rejects.toThrow("the passkey was not accepted");
});

function confirmOutcome(verified: boolean) {
  browserWith({ get: () => Promise.resolve(signing) });
  return confirmWithPasskey(PATHS, answering(Response.json({ challenge: "AQID" }), Response.json({ verified })).record);
}
