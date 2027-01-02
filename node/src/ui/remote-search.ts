// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A search that the server answers while the person types.
import { useEffect, useRef, useState } from "react";

export interface RemoteSearch<R> {
  /** The answer for the present words; null while there are none, while one is awaited and after a failure. */
  answer: R | null;
  /** The present words have no answer yet. */
  waiting: boolean;
  failed: boolean;
  /** The server answers no more because the sign-in has ended. */
  signedOut: boolean;
  /** Asks for the same words once more. */
  retry: () => void;
}

interface Answered<R> {
  text: string;
  answer: R | null;
  failed: boolean;
  signedOut: boolean;
}

const UNASKED = { text: "", answer: null, failed: false, signedOut: false };

/**
 * Asks once the typing has rested for `restMs`, and gives up what an older text had asked for: its answer is neither shown nor
 * read. `ask` is the one of the latest render when it is called; a caller whose search depends on more than the words, such as
 * a chosen scope, draws the search anew when that changes.
 */
export function useRemoteSearch<R>(typed: string, ask: (text: string, signal: AbortSignal) => Promise<R | "signedOut">, restMs: number): RemoteSearch<R> {
  const text = typed.trim();
  const [answered, setAnswered] = useState<Answered<R>>(UNASKED);
  const [attempt, setAttempt] = useState(0);
  const asker = useRef(ask);
  asker.current = ask;
  useEffect(() => {
    if (!text) {
      setAnswered(UNASKED);
      return undefined;
    }
    const request = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const answer = await asker.current(text, request.signal);
        // an answer of words that were replaced must not stand over that of the newer ones
        if (request.signal.aborted) return;
        setAnswered(answer === "signedOut" ? { text, answer: null, failed: false, signedOut: true } : { text, answer: answer as R, failed: false, signedOut: false });
      } catch (failure) {
        // a search that a newer one replaced is no failure
        if (request.signal.aborted) return;
        console.error("the search failed", failure);
        setAnswered({ text, answer: null, failed: true, signedOut: false });
      }
    }, restMs);
    return () => {
      clearTimeout(timer);
      request.abort();
    };
  }, [text, restMs, attempt]);
  // what failed goes, so that the search waits again for the same words
  const retry = () => {
    setAnswered(UNASKED);
    setAttempt((before) => before + 1);
  };
  const waiting = text !== answered.text;
  // the answer of an older text is not shown, not even before the effect above has run
  const { answer, failed, signedOut } = waiting ? UNASKED : answered;
  return { answer, waiting, failed, signedOut, retry };
}
