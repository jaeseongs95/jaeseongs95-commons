// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What does not fit the window.
function layout(args) {
  const { settings, leastTarget, leastFieldText } = args;
  const problems = wordsAndColumns(args);
  const width = document.documentElement.clientWidth;
  problems.push(...sideways(width));
  for (const table of document.querySelectorAll("table:has(" + settings.column + ")")) {
    const hiddenWidth = table.offsetWidth - table.parentElement.clientWidth;
    if (table.checkVisibility() && hiddenWidth > 0) {
      problems.push("the list " + table.caption?.textContent + " is wider than its box by " + hiddenWidth);
    }
  }
  for (const text of cutText(document.body, width, settings.hidden)) problems.push("cut: " + text);
  for (const target of smallTargets(leastTarget, settings)) problems.push("small target: " + target);
  // a range, the edge of a column, shows no text
  for (const field of document.querySelectorAll("input:not([type=hidden], [type=checkbox], [type=radio], [type=range]), "
      + "select, textarea")) {
    const size = parseFloat(getComputedStyle(field).fontSize);
    if (field.checkVisibility() && size < leastFieldText) problems.push("small text in " + (field.name || field.id) + ": " + size);
    if (field.placeholder && !field.value && field.tagName === "INPUT" && getComputedStyle(field).textOverflow !== "ellipsis") {
      problems.push("a placeholder that is cut in a letter: " + field.placeholder);
    }
  }
  for (const time of document.querySelectorAll(settings.content + " time")) {
    const lines = new Set([...time.getClientRects()].map((r) => Math.round(r.top)));
    if (time.checkVisibility() && lines.size > settings.mostTimeLines) {
      problems.push("a time in " + lines.size + " lines: " + time.textContent);
    }
  }
  for (const el of document.querySelectorAll("a[href], button, select, summary, " + settings.column + " input[type=range]")) {
    const usable = !el.disabled && el.getAttribute("aria-disabled") !== "true";
    // the edge of a column is dragged, not pressed; the pointer is on the element around its input
    const edge = el.matches("input[type=range]");
    const pointer = edge ? "col-resize" : "pointer";
    const cursor = getComputedStyle(edge ? el.parentElement : el).cursor;
    if (el.checkVisibility() && usable !== (cursor === pointer)) problems.push("cursor " + cursor + ": " + el.outerHTML);
  }
  return problems;
}
