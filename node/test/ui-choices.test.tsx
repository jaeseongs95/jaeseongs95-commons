// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The parts with which a person chooses, orders and keeps.
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { beforeEach, expect, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { Button } from "../src/ui/button.js";
import { CheckList } from "../src/ui/check-list.js";
import { OrderList } from "../src/ui/order-list.js";
import { SavedSecret } from "../src/ui/saved-secret.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UI");

beforeEach(() => texts("en"));

const options = (many: number) => Array.from({ length: many }, (_, index) => ({ value: `v${index}`, label: `choice ${index}` }));
const list = (many: number, onToggle: (value: string, on: boolean) => void) => (
  <CheckList options={options(many)} checked={["v1"]} name="chosen" label="tags" summary={(count) => `${count} chosen`} onToggle={onToggle} />
);

// TODO-CASE up to eight choices stand open, and more are opened on request and found by name
test("up to eight choices stand open, and more are opened on request and found by name", async () => {
  const user = userEvent.setup({ delay: null });
  const toggled = vi.fn();
  const view = show(list(8, toggled));
  expect(screen.queryByRole("searchbox")).toBeNull();
  expect(screen.getAllByRole("checkbox")).toHaveLength(8);

  view.rerender(list(9, toggled));
  await user.click(screen.getByText("1 chosen"));
  await user.type(screen.getByRole("searchbox", { name: `tags ${t("ui.findByName")}` }), "choice 7");
  await user.click(screen.getByRole("checkbox", { name: "choice 7" }));

  expect(screen.getAllByRole("checkbox")).toHaveLength(1);
  expect(toggled).toHaveBeenCalledExactlyOnceWith("v7", true);
});

// TODO-CASE a step moves an item by one place, and the ends have no way past themselves
test("a step moves an item by one place, and the ends have no way past themselves", async () => {
  const user = userEvent.setup({ delay: null });
  const moved = vi.fn();
  show(<OrderList items={[{ key: "a", title: "A" }, { key: "b", title: "B" }]} onMove={moved} upLabel={(key) => `up ${key}`} downLabel={(key) => `down ${key}`} />);

  expect(screen.getByRole<HTMLButtonElement>("button", { name: "up a" }).disabled).toBe(true);
  expect(screen.getByRole<HTMLButtonElement>("button", { name: "down b" }).disabled).toBe(true);
  await user.click(screen.getByRole("button", { name: "up b" }));

  expect(moved).toHaveBeenCalledExactlyOnceWith(1, 0);
});

// TODO-CASE a secret stays until the person says that it is stored, and without anything to lose it closes at once
test("a secret stays until the person says that it is stored, and without anything to lose it closes at once", async () => {
  const user = userEvent.setup({ delay: null });
  const closed = vi.fn();
  const view = show(<SavedSecret title="made" facts={[["secret", "s3cret"]]} savedLabel="stored" onClose={closed} />);
  const close = () => screen.getByRole<HTMLButtonElement>("button", { name: t("common.close") });
  expect(close().disabled).toBe(true);
  await user.click(screen.getByRole("checkbox", { name: "stored" }));
  await user.click(close());
  expect(closed).toHaveBeenCalledOnce();

  view.rerender(<SavedSecret key="next" title="made" facts={[]} onClose={closed} focus />);
  expect(close().disabled).toBe(false);
  expect(document.activeElement?.textContent).toContain("made");
});

// TODO-CASE a part that is drawn without the provider of the application says so
test("a part that is drawn without the provider of the application says so", () => {
  vi.spyOn(console, "error").mockImplementation(() => {});

  expect(() => render(<Button>press</Button>)).toThrow("UiProvider");
});
