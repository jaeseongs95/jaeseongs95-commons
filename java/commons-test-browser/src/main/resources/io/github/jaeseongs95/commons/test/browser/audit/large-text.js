// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// With larger text: what scrolls sideways or is cut, and a list that scrolls without the button of its columns in sight.
function largeText(args) {
  const width = document.documentElement.clientWidth;
  const problems = sideways(width);
  for (const text of cutText(document.body, width, args.settings.hidden)) problems.push("cut: " + text);
  for (const table of document.querySelectorAll("table")) {
    const button = table.parentElement.querySelector(args.settings.columnsButton);
    const box = table.parentElement.getBoundingClientRect();
    if (!table.checkVisibility() || table.offsetWidth <= table.parentElement.clientWidth) continue;
    const at = button?.getBoundingClientRect();
    if (!at || at.left < box.left - 1 || at.right > box.right + 1) {
      problems.push("the button of the columns of " + table.caption?.textContent + " is out of sight");
    }
  }
  return problems;
}
