// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A text file that the person chose, read as a text box takes it.

export type TextFile = { text: string } | { problem: "unreadable" | "notUtf8" | "tooLong" };

/**
 * The text of a UTF-8 file, its line breaks as one LF, as a text box holds them. `maxLength` counts the characters of the text as
 * a text box does, or is null for any length; a file that is too large to fit it is not read at all.
 */
export async function readTextFile(file: Blob, maxLength: number | null): Promise<TextFile> {
  // a counted character takes at most 3 bytes, also with the two of a line break, and a byte order mark 3 more
  if (maxLength !== null && file.size > maxLength * 3 + 3) return { problem: "tooLong" };
  let bytes: ArrayBuffer;
  try {
    bytes = await file.arrayBuffer();
  } catch (failure) {
    // such as a file that was moved or may not be read
    console.error("the chosen file could not be read", failure);
    return { problem: "unreadable" };
  }
  let text: string;
  try {
    text = new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch (notUtf8) {
    if (!(notUtf8 instanceof TypeError)) throw notUtf8;
    return { problem: "notUtf8" };
  }
  text = text.replace(/\r\n?/g, "\n");
  return maxLength !== null && text.length > maxLength ? { problem: "tooLong" } : { text };
}
