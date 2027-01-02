// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// What breaks a rule of WCAG 2.2 up to level AA, as axe finds it, each element with its name and its whole markup; with
// args.colorsOnly only the rule about the contrast of the colors.
function axeViolations(args) {
  // axe.min.js, which the browser has run before, leaves itself in the window
  const { axe } = window;
  return axe.run(document, {
    runOnly: args.colorsOnly ? { type: "rule", values: ["color-contrast"] }
      : { type: "tag", values: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"] },
    resultTypes: ["violations"]
  }).then((result) => result.violations.flatMap((rule) => rule.nodes.map((node) => {
    // a target of more than one selector is inside of a frame or a shadow tree, where axe's own markup is what there is
    const element = node.target.length === 1 && typeof node.target[0] === "string" ? document.querySelector(node.target[0]) : null;
    const name = element ? (element.getAttribute("aria-label") ?? element.textContent).trim() : "";
    return (rule.id === "color-contrast" ? args.theme + " " : "") + "axe " + rule.id + ": " + node.target.join(" ")
        + (name ? " \"" + name + "\"" : "") + " " + (element ? element.outerHTML : node.html).replace(/\s+/g, " ");
  })));
}
