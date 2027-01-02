// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The content of one file on a page of its own: a picture, a Markdown text with its source, or numbered lines.
import type { ReactNode } from "react";
import { t } from "../core/i18n.js";
import { Disclosure } from "../ui/layout.js";
import { Markdown } from "../ui/markdown.js";
import { TextBox } from "../ui/more.js";
import { useKit } from "./kit.js";
import { NumberedText } from "./numbered-text.js";

const isMarkdown = (name: string, mediaType: string) =>
  mediaType.split(";", 1)[0]!.trim().toLowerCase() === "text/markdown" || /\.(md|markdown)$/i.test(name);

/** The headings of a file stand apart in size, as they do where it was written; the page demotes them below its own title. */
const HEADINGS = "[&_h2]:text-xl [&_h3]:text-lg [&_h4]:text-md";

export function FilePreview({ name, mediaType, image, text, otherwise }: {
  name: string;
  mediaType: string;
  /** The address of the picture, for a file that is one. */
  image?: string | null;
  /** The words of a file that is read as text. */
  text?: string | null;
  /** What stands for a file that is neither. */
  otherwise: ReactNode;
}) {
  const { sheet } = useKit();
  if (image != null) return <img src={image} alt={name} className="max-w-full rounded-md border" />;
  if (text == null) return otherwise;
  if (!isMarkdown(name, mediaType)) return <NumberedText text={text} label={name} wrapped={sheet} find />;
  return (
    <>
      <TextBox label={name}>
        <Markdown text={text} under={1} className={HEADINGS} />
      </TextBox>
      {/* the text above holds the same words, so the source, which can be very long, waits until it is asked for */}
      <Disclosure later title={t("attachment.viewer.source")}>
        <NumberedText text={text} label={t("attachment.viewer.source")} wrapped={sheet} find />
      </Disclosure>
    </>
  );
}
