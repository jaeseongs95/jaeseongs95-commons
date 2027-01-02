// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Whether a current link of a navigation, by its place among them, looks different from the link beside it and has a ring
// when it has the focus.
function currentItem(args) {
  const { settings, index } = args;
  const problems = [];
  const one = [...document.querySelectorAll(settings.navigation + " a[aria-current=page]")].filter((el) => el.checkVisibility())[index];
  const other = [...one.closest(settings.navigation).querySelectorAll("a:not([aria-current])")].find((el) => el.checkVisibility());
  const forced = matchMedia("(forced-colors: active)").matches;
  const look = (el) => {
    const style = getComputedStyle(el);
    return [style.backgroundColor, ...(forced ? [] : [style.borderBottomColor, style.boxShadow, style.color])].join();
  };
  if (look(one) === look(other)) problems.push("looks like the others: " + one.outerHTML);
  one.focus({ focusVisible: true });
  const ring = getComputedStyle(one);
  if (ring.outlineStyle === "none" || parseFloat(ring.outlineWidth) < 2) problems.push("no ring: " + one.outerHTML);
  return problems;
}
