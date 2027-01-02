// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A search that the server answers while the person types.
import { act, renderHook, waitFor } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test, vi } from "vitest";
import { useRemoteSearch } from "../src/ui/remote-search.js";

veridgerKind("UNIT");

// TODO-CASE the answer of words that were replaced is neither shown nor read, and no words ask nothing
test("the answer of words that were replaced is neither shown nor read, and no words ask nothing", async () => {
  const asked: { text: string; signal: AbortSignal; answer: (value: string) => void }[] = [];
  const ask = (text: string, signal: AbortSignal) => new Promise<string>((answer) => asked.push({ text, signal, answer }));
  const { result, rerender } = renderHook((typed: string) => useRemoteSearch(typed, ask, 0), { initialProps: "" });
  expect(result.current).toMatchObject({ answer: null, waiting: false });

  rerender("a");
  await waitFor(() => expect(asked).toHaveLength(1));
  rerender("ab ");
  await waitFor(() => expect(asked).toHaveLength(2));
  expect(asked[0]!.signal.aborted).toBe(true);
  await act(async () => asked[0]!.answer("for a"));
  expect(result.current).toMatchObject({ answer: null, waiting: true });

  await act(async () => asked[1]!.answer("for ab"));
  expect(asked[1]!.text).toBe("ab");
  expect(result.current).toMatchObject({ answer: "for ab", waiting: false });
});

// TODO-CASE a failed search is asked again on request, and an ended sign-in is told apart from a failure
test("a failed search is asked again on request, and an ended sign-in is told apart from a failure", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});
  const ask = vi.fn<() => Promise<string | "signedOut">>().mockRejectedValueOnce(new Error("no answer")).mockResolvedValue("signedOut");
  const { result } = renderHook(() => useRemoteSearch("a", ask, 0));
  await waitFor(() => expect(result.current.failed).toBe(true));

  act(() => result.current.retry());
  expect(result.current).toMatchObject({ failed: false, waiting: true });

  await waitFor(() => expect(result.current.signedOut).toBe(true));
  expect(result.current).toMatchObject({ answer: null, failed: false, waiting: false });
});
