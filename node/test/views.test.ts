// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The checks of the testing entry on the names of controls and the least lengths of fields.
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { expect, test } from "vitest";
import { namesWithoutShownText, untoldLeastLengths } from "../src/testing/views.js";

veridgerKind("UNIT");

// TODO-CASE a name of its own that does not hold the words that a control shows is told
test("a name of its own that does not hold the words that a control shows is told", () => {
  const root = document.createElement("div");
  root.innerHTML = [
    '<button aria-label="Delete: alpha">Delete<span aria-hidden="true">x</span></button>',
    '<a aria-label="Open the list" href="/list">Show…</a>',
    '<button aria-label="Close"></button>',
    "<button>Plain</button>",
  ].join("");

  expect(namesWithoutShownText(root)).toEqual({ compared: 2, wrong: ['"show" is not in "Open the list"'] });
});

// TODO-CASE a field with a least length that neither its label nor its hint says is told, in each bundle of texts
test("a field with a least length that neither its label nor its hint says is told, in each bundle of texts", () => {
  const view = {
    name: "form.tsx",
    text: [
      '<Field label={t("reason")} hint={t("reason.hint")}>{(control) => <Input {...control} minLength={10} />}</Field>',
      '<Field label={t("code", "4")}>{(control) => <Input {...control} minLength={4} />}</Field>',
      '<Field label={t("name")}>{(control) => <Input {...control} minLength={3} />}</Field>',
    ].join("\n"),
  };
  const told = { reason: "Reason", "reason.hint": "At least 10 characters", code: "Code of {0}", name: "Name of 3" };

  expect(untoldLeastLengths([view], [told])).toEqual({ fields: 3, untold: [] });
  expect(untoldLeastLengths([view], [told, { ...told, "reason.hint": "Say why" }])).toEqual({
    fields: 3,
    untold: ['form.tsx: <Field label={t("reason")} hint={t("reason.hint")}>'],
  });
});
