// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Where a passkey sign-in leads: only to a page of this server.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test, vi } from "vitest";
import { signInWithPasskey } from "@/lib/passkey";

veridgerKind("CLI");

const bytes = new Uint8Array([1, 2, 3]).buffer;

/** A server that accepts the passkey and names `redirectUrl`, and a browser that signs with it. */
function accepting(redirectUrl: string) {
  vi.spyOn(globalThis, "fetch").mockImplementation((path) =>
    Promise.resolve(Response.json(String(path).endsWith("/options") ? { challenge: "AQID" } : { authenticated: true, redirectUrl })),
  );
  const get = () =>
    Promise.resolve({
      id: "key",
      rawId: bytes,
      type: "public-key",
      authenticatorAttachment: null,
      getClientExtensionResults: () => ({}),
      response: { authenticatorData: bytes, clientDataJSON: bytes, signature: bytes, userHandle: null },
    });
  Object.defineProperty(navigator, "credentials", { configurable: true, value: { get } });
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
      expect(await signInWithPasskey("token"), given).toBe(opened);
    }
  },
);

// TODO-CASE an address from the server is followed only on this origin: an empty one, a backslash form and another scheme lead nowhere else
test(
  "an address from the server is followed only on this origin: an empty one, a backslash form and another scheme lead nowhere else",
  async () => {
    accepting("");
    await expect(signInWithPasskey("token")).rejects.toThrow("the passkey was not accepted");
    for (const given of ["\\\\elsewhere.example/x", "/\\elsewhere.example/x", "javascript:alert(1)"]) {
      accepting(given);
      expect(await signInWithPasskey("token"), given).toBe("/");
    }
  },
);
