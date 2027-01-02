// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// While the server works on something, its status is asked again and again. A changed state loads the page anew: another
// version of the server brings its own scripts and styles.
import { useEffect, useRef, useState } from "react";
import { ask } from "./ask.js";

const POLL_MS = 2000;
const MAX_MS = 15000;

/** What the page shows of the status: the state and the version of the server. */
export interface PolledStatus {
  state: string;
  version: string;
}

export interface PollWords {
  /** The server does not answer, as while it starts again. */
  restarting: string;
  /** An answer with this HTTP status could not be read. */
  failed: (status: number) => string;
}

/** The state that an answer holds (`state`, and `currentVersion` where the server says it); one that holds none cannot be read. */
async function snapshotOf(answer: Response): Promise<{ state: string; currentVersion?: string }> {
  const snapshot = (await answer.json()) as { state?: string; currentVersion?: string } | null;
  if (!snapshot?.state) throw new SyntaxError("the answer holds no state");
  return { ...snapshot, state: snapshot.state };
}

/**
 * Follows `url` while `current` is one of `waitingStates`. Gives what to tell while the status is followed: null as long as the
 * server answers.
 */
export function useStatusPoll(url: string, current: PolledStatus, waitingStates: readonly string[], words: PollWords): string | null {
  const [trouble, setTrouble] = useState<string | null>(null);
  // the words are made anew with each drawing of the page, which is no reason to start the questions anew
  const said = useRef(words);
  said.current = words;
  const waits = waitingStates.includes(current.state);
  const { state, version } = current;
  useEffect(() => {
    if (!waits) return undefined;
    const abort = new AbortController();
    let timer = 0;
    let failures = 0;
    const backOff = (text: string) => {
      failures = Math.min(failures + 1, 4);
      setTrouble(text);
      return Math.min(POLL_MS * 2 ** (failures - 1), MAX_MS);
    };
    const poll = async () => {
      let status = 0;
      let delay = POLL_MS;
      try {
        const answer = await ask(url, { cache: "no-store", headers: { Accept: "application/json" }, signal: abort.signal });
        status = answer.status;
        if (status === 401 || status === 403 || answer.redirected) return location.reload();
        if (answer.ok) {
          const snapshot = await snapshotOf(answer);
          // the page that asked has gone: what it would do with the answer, the next page does itself
          if (abort.signal.aborted) return undefined;
          failures = 0;
          setTrouble(null);
          if (snapshot.state !== state || (snapshot.currentVersion && snapshot.currentVersion !== version)) return location.reload();
        } else {
          delay = backOff(status >= 500 ? said.current.restarting : said.current.failed(status));
        }
      } catch (failure) {
        if (abort.signal.aborted) return undefined;
        console.error("the status could not be read", failure);
        // an answer that is no status comes from a running server; only a lost connection means a restart
        delay = backOff(failure instanceof SyntaxError ? said.current.failed(status) : said.current.restarting);
      }
      if (!abort.signal.aborted) timer = window.setTimeout(poll, delay);
      return undefined;
    };
    timer = window.setTimeout(poll, POLL_MS);
    return () => {
      abort.abort();
      window.clearTimeout(timer);
    };
  }, [url, state, version, waits]);
  return trouble;
}
