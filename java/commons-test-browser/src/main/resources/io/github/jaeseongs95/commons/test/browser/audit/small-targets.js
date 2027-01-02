// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The links and controls of the page that are smaller than least in either direction. A click on its label ticks a box, so
// the label is the target of the box. A link in a sentence has the height of its line (WCAG 2.2, 2.5.8). The edge of a column
// needs only the 24 pixels of that rule: the column settings beside it set the same width with controls of the full size.
const smallTargets = (least) => {
  const inSentence = (el) => {
    if (!el.matches("a") || getComputedStyle(el).display !== "inline") return false;
    let block = el.parentElement;
    while (getComputedStyle(block).display === "inline") block = block.parentElement;
    const rest = block.cloneNode(true);
    for (const other of rest.querySelectorAll("a, button, " + args.settings.hidden)) other.remove();
    return /[\p{L}\p{N}]/u.test(rest.textContent);
  };
  const small = [];
  for (const el of document.querySelectorAll("a[href], button, summary, select, textarea, input:not([type=hidden]), "
      + "[role=menuitem], [tabindex='0']:is([role], fieldset):not([role=region])")) {
    if (!el.checkVisibility({ visibilityProperty: true }) || el.closest(args.settings.hidden)) continue;
    const box = el.matches("[type=checkbox], [type=radio]") && el.labels[0] || el;
    const rect = box.getBoundingClientRect();
    if (rect.width === 0 || rect.height === 0 || inSentence(el)) continue;
    const size = el.matches(args.settings.column + " input[type=range]") ? Math.min(least, 24) : least;
    if (rect.height < size - 0.5 || rect.width < size - 0.5) {
      small.push(el.outerHTML.replace(/\s+/g, " ") + " " + Math.round(rect.width) + "x" + Math.round(rect.height));
    }
  }
  return small;
};
