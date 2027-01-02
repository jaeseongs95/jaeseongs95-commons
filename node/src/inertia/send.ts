// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// How a request of a passkey ceremony is sent: it is a write that does not pass through the pages.
import { isOld } from "../core/page-state.js";
import type { Send } from "../core/passkey.js";
import { ask } from "./ask.js";
import { forgetPages } from "./page-cache.js";
import { csrfToken } from "./requests.js";
import { current } from "./running.js";

/**
 * The `send` of a ceremony. Nothing is written from an old page; what was kept before the request, or during it, may say
 * something else now; and a 401 means that the sign-in has ended, except while `signingIn`, where it says that the passkey is
 * not the right one.
 */
export const guardedSend =
  ({ signingIn }: { signingIn: boolean }): Send =>
  async (path, init) => {
    if (isOld()) throw new Error("the page has not been checked");
    forgetPages();
    const headers = new Headers(init.headers);
    const token = csrfToken();
    if (token) headers.set(current().options.headers.csrf, token);
    return (signingIn ? fetch : ask)(path, { ...init, headers }).finally(forgetPages);
  };
