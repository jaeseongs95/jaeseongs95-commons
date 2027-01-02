// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Whether the element that the selector finds is inside of the window, and no text in it is cut.
function insideWindow(args) {
  const shown = document.querySelector(args.selector);
  const box = shown.getBoundingClientRect();
  const problems = cutText(shown, box.right, args.settings.hidden).map((text) => "cut: " + text);
  if (box.left < 0 || box.top < 0 || box.right > innerWidth + 0.5 || box.bottom > innerHeight + 0.5) {
    problems.push("outside of the window: " + [box.left, box.top, box.right, box.bottom].map(Math.round).join(","));
  }
  return problems;
}
