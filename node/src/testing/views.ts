// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What the controls of a screen and the fields of the views tell a person who hears or speaks to the page.
import type { Source } from "./colors.js";

const plain = (text: string) => text.replace(/…/g, "").replace(/\s+/g, " ").trim().toLowerCase();

/** The text of a control that is seen: without what is hidden from the eye or is a mere sign. */
function shown(element: Element): string {
  const copy = element.cloneNode(true) as Element;
  copy.querySelectorAll('[aria-hidden="true"], .sr-only').forEach((hidden) => hidden.remove());
  return plain(copy.textContent ?? "");
}

/**
 * Looks at every button, link and summary below `root` that has a name of its own (`aria-label`) and shows a text: the name
 * must hold the text, or a person who speaks the words cannot press it. `compared` tells how many were looked at.
 */
export function namesWithoutShownText(root: Element): { compared: number; wrong: string[] } {
  const wrong: string[] = [];
  let compared = 0;
  for (const control of root.querySelectorAll("button, a, summary")) {
    const given = control.getAttribute("aria-label");
    const text = shown(control);
    if (given === null || text === "") continue;
    compared += 1;
    if (!plain(given).includes(text)) wrong.push(`"${text}" is not in "${given}"`);
  }
  return { compared, wrong };
}

/**
 * Looks at every field of the views that asks for a least length (`minLength={n}` inside a `<Field>`): the label or the hint
 * must say the number, in every bundle of texts, as an argument of a message or within it. `fields` tells how many were
 * looked at.
 */
export function untoldLeastLengths(
  views: readonly Source[],
  bundles: readonly Record<string, string>[],
): { fields: number; untold: string[] } {
  const untold = new Set<string>();
  let fields = 0;
  for (const { name, text } of views) {
    for (const found of text.matchAll(/minLength=\{(\d+)}/g)) {
      fields += 1;
      const field = text.slice(text.lastIndexOf("<Field ", found.index), found.index);
      const opening = field.slice(0, field.indexOf("{(control)"));
      // the label and the hint may join several messages
      const keys = [...opening.matchAll(/\bt\("([\w.]+)"([^)]*)\)/g)];
      for (const bundle of bundles) {
        // a length that is an argument of the message stands beside its key
        if (!keys.some(([, key, args]) => bundle[key!]?.includes(found[1]!) || args!.includes(`"${found[1]}"`))) {
          untold.add(`${name}: ${opening.trim()}`);
        }
      }
    }
  }
  return { fields, untold: [...untold] };
}
