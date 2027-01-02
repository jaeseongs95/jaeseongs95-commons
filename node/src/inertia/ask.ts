// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A request beside the pages (fetch). It notices that the sign-in has ended, as a request of a page does.
import { sessionEnded } from "./page-visits.js";
import { current } from "./running.js";

/** Whether the answer says that nobody is signed in. */
async function endsSession(response: Response): Promise<boolean> {
  const { signInPath, staysSignedIn } = current().options.session;
  if (response.redirected && new URL(response.url).pathname === signInPath) return true;
  if (response.status !== 401) return false;
  // a 401 of a person who is signed in, such as a passkey that was not accepted
  return !staysSignedIn(response.status, await response.clone().text());
}

/** `fetch`, whose answer the caller reads as before. */
export async function ask(address: string, init?: RequestInit): Promise<Response> {
  const response = await fetch(address, init);
  if (await endsSession(response)) sessionEnded();
  return response;
}
