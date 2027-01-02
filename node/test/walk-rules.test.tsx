// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The walk over the screens of the sample console on each device: it reaches what it is to look at and finds nothing there, and
// it finds each broken rule on a screen that breaks them.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { t } from "../src/core/i18n.js";
import type { Device } from "../src/core/types.js";
import { describeFinding, type WalkDanger, type WalkEmpty, type WalkScreen, walkRules, type WalkWords } from "../src/testing/walk.js";
import { openPage, sample, withProps } from "./console-app.js";

veridgerKind("UNIT");

/** Every screen is opened many times. */
const LONG = 600_000;

const screenOf = (name: string): WalkScreen => ({ name, page: sample(name) });

const words = (): WalkWords => ({
  question: t("modal.dirtyMessage"),
  keep: t("modal.dirtyKeep"),
  discard: t("modal.dirtyDiscard"),
  cancel: t("common.cancel"),
  close: t("common.close"),
  resets: [t("common.resetFilters")],
  navigation: "menu",
  location: t("nav.location"),
  headLeft: [],
});

const danger: WalkDanger = { names: /\b(delete|remove|revoke)\b/i };

const empty: WalkEmpty = {
  narrows: (one) => one.name === "tasks",
  // without the parameter that the search box sends there is nothing to narrow by, and the walk reaches no narrowed list
  filtered: (one, parameters) => (parameters.includes("q") ? withProps(one.page, { rows: [], q: "nothing" }) : one.page),
};

// TODO-CASE the walk reaches every rule on the screens of the sample console on each device and finds nothing wrong there
test.each(["desktop", "tablet", "phone"] as const)(
  "the walk reaches every rule on the screens of the sample console on a %s and finds nothing wrong there",
  async (device: Device) => {
    const screens = ["tasks", "files", "notes", "settings", "tabbed", "secret", "entries"].map(screenOf);

    const report = await walkRules({ open: openPage, screens, devices: [device], locales: ["en", "ko"], words, danger, empty });

    expect(report.findings.map(describeFinding)).toEqual([]);
    expect(report.walked).toEqual(screens.map((one) => ({ screen: one.name, device })));
    expect(report.nothingToOpen.map((one) => one.screen)).toEqual(["notes", "settings"]);
    expect(report.destroying).toEqual(["entries"]);
    expect(report.searched).toEqual(["entries"]);
    expect(report.serverFiltered).toEqual(["tasks"]);
    expect(report.withoutMenu).toEqual([]);
    expect(report.dialogForms).toBeGreaterThan(0);
    expect(report.pageForms).toBeGreaterThan(0);
    expect(report.signs).toBeGreaterThan(0);
  },
  LONG,
);

// TODO-CASE the walk finds each broken rule on a screen that breaks them, with the way to it
test.each(["desktop", "phone"] as const)(
  "the walk finds each broken rule on a screen that breaks them, on a %s",
  async (device: Device) => {
    const report = await walkRules({
      open: openPage,
      screens: [screenOf("careless")],
      devices: [device],
      locales: ["en"],
      words,
      danger,
      empty,
    });

    const found = report.findings.map((one) => `${one.check} | ${one.trail.join(" > ")}`);
    expect([...new Set(found)].sort()).toEqual([
      "destroys-without-asking | Delete all",
      "empty-without-reset | ",
      "leaves-typed-input | Edit note",
      "tab-and-menu | ",
      "unnamed-control | ",
    ]);
    expect(report.tabsCompared).toBeGreaterThan(0);
  },
  LONG,
);

// TODO-CASE a walk with nothing to walk or with two screens of one name is refused
test("a walk with nothing to walk or with two screens of one name is refused", async () => {
  const options = { open: openPage, devices: ["desktop"] as const, locales: ["en"], words, danger, empty };

  await expect(walkRules({ ...options, screens: [] })).rejects.toThrow("nothing to walk");
  await expect(walkRules({ ...options, screens: [screenOf("notes"), screenOf("notes")] })).rejects.toThrow("two screens have one name");
});
