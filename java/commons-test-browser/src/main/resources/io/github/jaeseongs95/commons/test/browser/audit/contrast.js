// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The texts, links among words and fields that do not stand out from their ground enough; args.theme names the theme shown.
// Of a page under a popup only the popup is looked at.
function contrast(args) {
  const { settings, theme } = args;
  // what lies under a popup was looked at before the popup was opened
  const root = [...document.querySelectorAll(settings.popups)]
      .filter((one) => one.checkVisibility({ visibilityProperty: true }) && !one.hasAttribute("data-ending-style")).at(-1)
      ?? document.body;
  const problems = new Set();
  // whatever form a style names its color in, a pixel of a canvas tells it in red, green and blue
  const pixel = document.createElement("canvas").getContext("2d", { willReadFrequently: true });
  const known = new Map();
  const parseColor = (raw) => {
    if (!known.has(raw)) {
      pixel.clearRect(0, 0, 1, 1);
      pixel.fillStyle = raw;
      pixel.fillRect(0, 0, 1, 1);
      const [r, g, b, a] = pixel.getImageData(0, 0, 1, 1).data;
      known.set(raw, { r, g, b, a: a / 255 });
    }
    return known.get(raw);
  };
  const composite = (src, dst) => {
    const a = src.a + dst.a * (1 - src.a);
    if (a <= 0) return { r: 255, g: 255, b: 255, a: 1 };
    return {
      r: (src.r * src.a + dst.r * dst.a * (1 - src.a)) / a,
      g: (src.g * src.a + dst.g * dst.a * (1 - src.a)) / a,
      b: (src.b * src.a + dst.b * dst.a * (1 - src.a)) / a,
      a
    };
  };
  const lum = (c) => {
    const ch = (v) => {
      const s = v / 255;
      return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    };
    return 0.2126 * ch(c.r) + 0.7152 * ch(c.g) + 0.0722 * ch(c.b);
  };
  const ratio = (a, b) => {
    const la = lum(a);
    const lb = lum(b);
    return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
  };
  const canvasBg = { r: 255, g: 255, b: 255, a: 1 };
  const fade = (color, op) => ({ ...color, a: color.a * op });
  const opacityOf = (el) => parseFloat(getComputedStyle(el).opacity || "1");
  // What is seen of ink in el and of the ground beside it, once for each color of a gradient under it. An element is drawn with
  // all that is in it before its opacity fades it, so the ink and the ground come closer together.
  const drawn = (el, ink) => {
    const path = [];
    for (let cur = el; cur && cur.nodeType === 1; cur = cur.parentElement) path.unshift(getComputedStyle(cur));
    const draw = (i, under) => {
      if (i === path.length) return [{ ink: composite(ink, under), ground: under }];
      const base = composite(parseColor(path[i].backgroundColor) || fade(under, 0), under);
      const stops = path[i].backgroundImage.includes("linear-gradient")
        ? [...path[i].backgroundImage.matchAll(/rgba?\([^)]+\)/gi)].map((m) => parseColor(m[0])).filter(Boolean)
        : [fade(base, 0)];
      const op = parseFloat(path[i].opacity || "1");
      return stops.flatMap((stop) => draw(i + 1, composite(stop, base))).map((shown) =>
        ({ ink: composite(fade(shown.ink, op), under), ground: composite(fade(shown.ground, op), under) }));
    };
    return draw(0, canvasBg);
  };
  const worstOf = (el, ink) => drawn(el, ink).map((shown) => ({ ...shown, ratio: ratio(shown.ink, shown.ground) }))
    .reduce((worst, shown) => shown.ratio < worst.ratio ? shown : worst);
  const describe = (el) => el.tagName.toLowerCase() + (el.id ? "#" + el.id : "")
    + (typeof el.className === "string" && el.className.trim() ? "." + el.className.trim().split(/\s+/).join(".") : "");
  const isHiddenByClosedDetails = (el) => {
    for (let cur = el.closest("details:not([open])"); cur; cur = cur.parentElement?.closest("details:not([open])") || null) {
      const summary = cur.querySelector(":scope > summary");
      if (!summary || !summary.contains(el)) return true;
    }
    return false;
  };
  const fmtRgb = (c) => "rgb(" + Math.round(c.r) + "," + Math.round(c.g) + "," + Math.round(c.b) + ")";
  const checkedTextEls = new Set();
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    if (!node.data || !node.data.trim()) continue;
    const el = node.parentElement;
    if (!el || checkedTextEls.has(el)) continue;
    checkedTextEls.add(el);
    if (el.closest(settings.hidden + ", [hidden], dialog:not([open]), script, style, template, option, :disabled, "
        + "[aria-disabled='true']")) continue;
    if (isHiddenByClosedDetails(el)) continue;
    const cs = getComputedStyle(el);
    if (cs.display === "none" || cs.visibility === "hidden") continue;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) continue;
    if (!el.checkVisibility({ opacityProperty: true })) continue;
    const color = parseColor(cs.color);
    if (!color) continue;
    const { ratio: worst, ink, ground } = worstOf(el, color);
    const fs = parseFloat(cs.fontSize);
    const fw = parseInt(cs.fontWeight, 10) || 400;
    const min = (fs >= 24 || (fs >= 18.66 && fw >= 700)) ? 3.0 : 4.5;
    if (worst < min - 0.01) {
      problems.add(theme + " text-contrast: " + describe(el) + " ratio=" + worst.toFixed(2) + " (< " + min.toFixed(1) + ")"
        + " fg=" + fmtRgb(ink) + " bg=" + fmtRgb(ground) + " text=" + JSON.stringify(node.data.trim()));
    }
  }
  // a link among the words of a sentence shows by more than its color (WCAG 1.4.1)
  for (const link of root.querySelectorAll("p a[href]")) {
    const cs = getComputedStyle(link);
    if (cs.display !== "inline" || !link.checkVisibility() || link.closest("dialog:not([open])")) continue;
    const words = [...link.parentElement.childNodes]
      .filter((node) => node !== link && !node.matches?.("a, " + settings.hidden)).map((node) => node.textContent).join("");
    if (!/\p{L}/u.test(words) || cs.textDecorationLine.includes("underline")) continue;
    const [own, around] = [parseColor(cs.color), parseColor(getComputedStyle(link.parentElement).color)];
    if (own && around && ratio(own, around) < 3) {
      problems.add(theme + " link-in-text: " + describe(link) + " in " + describe(link.parentElement)
        + " ratio=" + ratio(own, around).toFixed(2) + " (< 3.0) and no underline");
    }
  }
  for (const field of root.querySelectorAll("input, select, textarea")) {
    if (field.type === "hidden" || field.type === "checkbox" || field.type === "radio") continue;
    if (field.closest(settings.hidden + ", [hidden], dialog:not([open]), details:not([open])")) continue;
    // the select under the drawn choice of a filter is there for the pointer and the keyboard alone
    if (opacityOf(field) === 0) continue;
    const cs = getComputedStyle(field);
    if (cs.display === "none" || cs.visibility === "hidden") continue;
    const rect = field.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) continue;
    const typed = parseColor(cs.color);
    const typedRatio = typed ? worstOf(field, typed).ratio : Infinity;
    if (typedRatio < 4.49) {
      problems.add(theme + " field-text-contrast: " + describe(field) + " ratio=" + typedRatio.toFixed(2) + " (< 4.5)");
    }
    if (parseFloat(cs.borderTopWidth) > 0 && cs.borderTopStyle !== "none") {
      const border = parseColor(cs.borderTopColor);
      if (border && border.a > 0) {
        const minBorder = worstOf(field.parentElement, fade(border, opacityOf(field))).ratio;
        if (minBorder < 2.99) {
          problems.add(theme + " control-border-contrast: " + describe(field) + " ratio=" + minBorder.toFixed(2) + " (< 3.0)");
        }
      }
    }
  }
  return [...problems];
}
