// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { beforeEach, expect, test } from "vitest";
import type { Filter } from "../src/console/kit.js";
import { isActive, parametersOf, valueText } from "../src/console/filters.js";
import { href } from "../src/core/links.js";
import { texts } from "./texts.js";

veridgerKind("UI");

// without the texts a text is told by its key, which a broken key would look like as well
beforeEach(() => texts("ko"));

const filter: Filter = {
  type: "select",
  multiple: true,
  name: "status",
  label: "상태",
  value: ["OPEN", "RESOLVED"],
  options: [
    { value: "", label: "전체" },
    { value: "OPEN", label: "열림" },
    { value: "RESOLVED", label: "해결" },
  ],
};

// TODO-CASE 고른 값 두 개는 같은 이름의 주소 매개변수 두 개가 되고, 비우면 주소에서 빠진다
test("고른 값 두 개는 같은 이름의 주소 매개변수 두 개가 되고, 비우면 주소에서 빠진다", () => {
  expect(href("/issues", parametersOf(filter))).toBe("/issues?status=OPEN&status=RESOLVED");
  expect(href("/issues", parametersOf({ ...filter, value: [] }))).toBe("/issues");
});

// TODO-CASE 여러 값을 고른 필터는 첫 값과 나머지 건수를 말하고, 빈 목록은 좁힌 것으로 치지 않는다
test("여러 값을 고른 필터는 첫 값과 나머지 건수를 말하고, 빈 목록은 좁힌 것으로 치지 않는다", () => {
  expect(valueText(filter)).toBe("열림 외 1건");
  expect(isActive(filter)).toBe(true);
  expect(isActive({ ...filter, value: [] })).toBe(false);
  expect(isActive({ ...filter, value: [""] })).toBe(false);
});
