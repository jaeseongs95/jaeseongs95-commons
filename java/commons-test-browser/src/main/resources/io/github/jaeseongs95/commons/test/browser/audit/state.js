// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What can be opened in the state as it is, and the mark of that state: what a person sees and what the browser keeps. The
// folds that were shut are shut again. What it looks like is told beside the mark: the markup without the names that the
// elements call each other by, which differ from one drawing to the next, and where the popups lie.
function state(args) {
  const shut = [...document.querySelectorAll("details:not([open])")];
  const found = openers(args.rules).map(({ key, name, declares, off }) => ({ key, name, declares, off }));
  const told = ["aria-selected", "aria-expanded", "aria-checked", "aria-pressed", "aria-sort", "aria-disabled", "disabled"];
  const mark = JSON.stringify([location.href, Boolean(window.__blocked), found.map((one) => one.key), overlays(args.rules).length,
      document.body.innerText,
      [...document.querySelectorAll(told.map((name) => "[" + name + "]").join())]
          .map((el) => told.map((name) => el.getAttribute(name)).join()),
      [...document.querySelectorAll("input, select, textarea")].map((field) => [field.value, field.checked]),
      { ...localStorage }, { ...sessionStorage }]);
  for (const fold of shut) fold.open = false;
  const names = / (?:id|for|aria-(?:labelledby|describedby|controls|owns|activedescendant))="[^"]*"/g;
  const places = overlays(args.rules).map((one) => one.getBoundingClientRect()).map((at) => [at.x, at.y, at.width, at.height]);
  return { openers: found, mark, looks: JSON.stringify([document.body.outerHTML.replace(names, ""), places]) };
}
