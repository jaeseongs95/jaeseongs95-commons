// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A text file that a person chose.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test, vi } from "vitest";
import { readTextFile } from "../src/core/text-file.js";

veridgerKind("UNIT");

/** A chosen file, which gives its bytes when it is read; the Blob of jsdom cannot. */
function chosen(content: string | number[]) {
  const bytes = typeof content === "string" ? new TextEncoder().encode(content) : new Uint8Array(content);
  const read = vi.fn(() => Promise.resolve(bytes.slice().buffer));
  return { file: { size: bytes.length, arrayBuffer: read } as unknown as Blob, read };
}

// TODO-CASE a file is read as a text box holds it, and one that is no UTF-8 or cannot be read is refused
test("a file is read as a text box holds it, and one that is no UTF-8 or cannot be read is refused", async () => {
  vi.spyOn(console, "error").mockImplementation(() => {});

  await expect(readTextFile(chosen("a\r\nb\rc\n").file, null)).resolves.toEqual({ text: "a\nb\nc\n" });
  await expect(readTextFile(chosen([0xc3, 0x28]).file, null)).resolves.toEqual({ problem: "notUtf8" });
  const lost = chosen("a");
  lost.read.mockRejectedValue(new DOMException("gone", "NotReadableError"));
  await expect(readTextFile(lost.file, null)).resolves.toEqual({ problem: "unreadable" });
});

// TODO-CASE a text longer than the limit is refused, and a file too large to fit it is not read
test("a text longer than the limit is refused, and a file too large to fit it is not read", async () => {
  await expect(readTextFile(chosen("abcd").file, 4)).resolves.toEqual({ text: "abcd" });
  await expect(readTextFile(chosen("abcde").file, 4)).resolves.toEqual({ problem: "tooLong" });

  const large = chosen("a".repeat(16));
  await expect(readTextFile(large.file, 4)).resolves.toEqual({ problem: "tooLong" });
  expect(large.read).not.toHaveBeenCalled();
});
