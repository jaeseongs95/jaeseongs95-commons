// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The smaller parts of a screen: groups of boxes, sections, steps, the time something ends, and counts.
import { act, fireEvent, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { useState } from "react";
import { beforeEach, expect, test, vi } from "vitest";
import { t } from "../src/core/i18n.js";
import { CheckGroups } from "../src/ui/check-groups.js";
import { CountFilter, CountLinks } from "../src/ui/counts.js";
import { ExclusiveDetails } from "../src/ui/exclusive-details.js";
import { ExpiryField } from "../src/ui/expiry-field.js";
import { useFirst } from "../src/ui/first.js";
import { Phrases } from "../src/ui/phrases.js";
import { useSingleSubmit } from "../src/ui/single-submit.js";
import { Badge, Status } from "../src/ui/status.js";
import { Steps } from "../src/ui/steps.js";
import { ChangeList, textPart, TextParts } from "../src/ui/text-parts.js";
import { texts } from "./texts.js";
import { show } from "./ui.js";

veridgerKind("UNIT");

beforeEach(() => texts("en"));

const box = (name: string) => screen.getByRole<HTMLInputElement>("checkbox", { name: new RegExp(`^${name}`) });

// TODO-CASE the box of a group stands for all of its boxes and tells when only some are ticked, and a box sends what the caller makes of its value
test("the box of a group stands for all of its boxes and tells when only some are ticked, and a box sends what the caller makes of its value", async () => {
  const user = userEvent.setup({ delay: null });
  const toggled = vi.fn();
  const groups = [{ key: "files", name: "Files", title: "All files", members: [{ value: "read", label: "Read" }, { value: "write", label: "Write" }] }];
  const drawn = (checked: string[]) => <CheckGroups groups={groups} checked={checked} onToggle={toggled} name="permission" sentValue={(value) => `files:${value}`} />;
  const view = show(drawn(["read"]));
  expect(box("All files").indeterminate).toBe(true);
  expect(box("All files").checked).toBe(false);
  expect(box("Read").value).toBe("files:read");
  expect(box("Read").name).toBe("permission");

  await user.click(box("All files"));
  expect(toggled).toHaveBeenLastCalledWith(["read", "write"], true);
  await user.click(box("Write"));
  expect(toggled).toHaveBeenLastCalledWith(["write"], true);

  view.rerender(drawn(["read", "write"]));
  expect(box("All files").indeterminate).toBe(false);
  expect(box("All files").checked).toBe(true);
});

// TODO-CASE the longer help of a box takes the place of its short line while it is open
test("the longer help of a box takes the place of its short line while it is open", async () => {
  const user = userEvent.setup({ delay: null });
  const member = { value: "admin", label: "Admin", hint: "Everything", help: { text: "Every action of every project.", label: "About admin" } };
  show(<CheckGroups groups={[{ key: "g", name: "Role", members: [member] }]} checked={[]} onToggle={() => {}} name="role" />);
  const help = screen.getByRole("button", { name: "About admin" });
  expect(screen.getByText("Everything")).toBeTruthy();
  expect(screen.queryByText("Every action of every project.")).toBeNull();

  await user.click(help);
  expect(help.getAttribute("aria-expanded")).toBe("true");
  expect(screen.queryByText("Everything")).toBeNull();
  expect(screen.getByText("Every action of every project.")).toBeTruthy();

  await user.click(help);
  expect(screen.getByText("Everything")).toBeTruthy();
});

const sections = (headHeight: number) => (
  <ExclusiveDetails
    headHeight={headHeight}
    items={[
      { key: "a", title: "First", content: "one" },
      { key: "b", title: "Second", content: "two" },
    ]}
  />
);

/** Opens the second section as the browser does and tells whether it was brought into view. */
function openSecond(container: HTMLElement): boolean {
  const [, second] = container.querySelectorAll("details");
  const scrolled = vi.fn();
  second!.scrollIntoView = scrolled;
  act(() => {
    second!.open = true;
    second!.dispatchEvent(new Event("toggle"));
  });
  return scrolled.mock.calls.length > 0;
}

// TODO-CASE the first of the long texts is open and all close each other, and one opened above the head of the screen is brought into view
test("the first of the long texts is open and all close each other, and one opened above the head of the screen is brought into view", () => {
  const view = show(sections(50));
  const [first, second] = view.container.querySelectorAll("details");
  expect(first!.open).toBe(true);
  expect(second!.open).toBe(false);
  expect(first!.getAttribute("name")).toBeTruthy();
  expect(second!.getAttribute("name")).toBe(first!.getAttribute("name"));
  // jsdom lays nothing out: the top of every box is 0, which is above a head of 50 pixels and not above none
  expect(openSecond(view.container)).toBe(true);
  view.unmount();

  expect(openSecond(show(sections(0)).container)).toBe(false);
});

// TODO-CASE the steps before the present one are marked as done and the present one is told
test("the steps before the present one are marked as done and the present one is told", () => {
  show(<Steps label="Setup" steps={["Name", "Key", "Done"]} current={2} doneLabel="done" />);
  const steps = within(screen.getByRole("list", { name: "Setup" })).getAllByRole("listitem");

  expect(steps.map((step) => step.getAttribute("aria-current"))).toEqual([null, "step", null]);
  expect(steps.map((step) => within(step).queryByText("done") !== null)).toEqual([true, false, false]);
});

const withoutMillis = (time: Date) => time.toISOString().replace(/\.\d{3}Z$/, "Z");

// TODO-CASE the time something ends is chosen with the picker or by days, and a half-typed one is sent as invalid
test("the time something ends is chosen with the picker or by days, and a half-typed one is sent as invalid", async () => {
  const user = userEvent.setup({ delay: null });
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(new Date("2027-03-01T00:00:00.000Z"));
  const told = vi.fn();
  show(<ExpiryField value="2027-03-02T00:00:00Z" onChange={told} label="Ends" name="expiresAt" quick={[{ label: "A week", days: 7 }, { label: "Never", days: 0 }]} />);
  const input = screen.getByLabelText<HTMLInputElement>("Ends");

  await user.click(screen.getByRole("button", { name: "A week" }));
  expect(told).toHaveBeenLastCalledWith("2027-03-08T00:00:00Z");
  await user.click(screen.getByRole("button", { name: "Never" }));
  expect(told).toHaveBeenLastCalledWith("");
  fireEvent.change(input, { target: { value: "2027-04-01T10:30" } });
  expect(told).toHaveBeenLastCalledWith(withoutMillis(new Date("2027-04-01T10:30")));

  Object.defineProperty(input, "validity", { configurable: true, value: { badInput: true } });
  fireEvent.change(input, { target: { value: "" } });
  expect(told).toHaveBeenLastCalledWith("invalid");
});

function Sent() {
  const [once, going] = useSingleSubmit();
  return (
    <form aria-label="sent" onSubmit={once}>
      {going ? "on its way" : "ready"}
    </form>
  );
}

// TODO-CASE a second send of a form is held back while the first is on its way, until the browser shows the page again
test("a second send of a form is held back while the first is on its way, until the browser shows the page again", () => {
  show(<Sent />);
  const form = screen.getByRole("form", { name: "sent" });

  expect(fireEvent.submit(form)).toBe(true);
  expect(fireEvent.submit(form)).toBe(false);
  expect(form.textContent).toBe("on its way");

  fireEvent(window, new Event("pageshow"));
  expect(form.textContent).toBe("ready");
  expect(fireEvent.submit(form)).toBe(true);
});

function First({ count }: { count: number }) {
  const { shown, more } = useFirst(Array.from({ length: count }, (_, index) => index), 10);
  return (
    <>
      <ul>
        {shown.map((one) => (
          <li key={one}>{one}</li>
        ))}
      </ul>
      {more}
    </>
  );
}

// TODO-CASE a list in a popup shows its beginning and the way to all of it only when more than two rows would be left
test("a list in a popup shows its beginning and the way to all of it only when more than two rows would be left", async () => {
  const user = userEvent.setup({ delay: null });
  const view = show(<First count={12} />);
  expect(screen.getAllByRole("listitem")).toHaveLength(12);
  expect(screen.queryByRole("button")).toBeNull();

  view.rerender(<First count={13} />);
  expect(screen.getAllByRole("listitem")).toHaveLength(10);
  await user.click(screen.getByRole("button", { name: t("ui.showAllCount", 13) }));
  expect(screen.getAllByRole("listitem")).toHaveLength(13);
});

// TODO-CASE phrases leave out what is not there, and no phrase at all draws nothing
test("phrases leave out what is not there, and no phrase at all draws nothing", () => {
  const view = show(<Phrases phrases={[{ text: "3 open", dot: "bg-info" }, false, { text: "1 done" }]} />);
  expect(view.container.textContent).toBe("3 open·1 done");

  view.rerender(<Phrases phrases={[false]} />);
  expect(view.container.innerHTML).toBe("");
});

function Filter({ told }: { told: (value: string | null) => void }) {
  const [chosen, setChosen] = useState<string | null>(null);
  return (
    <CountFilter
      label="State"
      chosen={chosen}
      onChoose={(value) => {
        told(value);
        setChosen(value);
      }}
      counts={[
        { value: "open", label: "Open", count: 2, tone: "info" },
        { value: "closed", label: "Closed", count: 0, tone: "good" },
      ]}
    />
  );
}

// TODO-CASE a count is a filter that a second press takes off, and a value that no record has is left out
test("a count is a filter that a second press takes off, and a value that no record has is left out", async () => {
  const user = userEvent.setup({ delay: null });
  const told = vi.fn();
  show(<Filter told={told} />);
  expect(screen.queryByRole("button", { name: /Closed/ })).toBeNull();
  const open = screen.getByRole("button", { name: /Open/ });

  await user.click(open);
  expect(open.getAttribute("aria-pressed")).toBe("true");
  await user.click(open);
  expect(open.getAttribute("aria-pressed")).toBe("false");
  expect(told.mock.calls).toEqual([["open"], [null]]);
});

// TODO-CASE every count leads to its list and is worded by the caller
test("every count leads to its list and is worded by the caller", () => {
  show(<CountLinks label="Tasks" told={(count) => `${count} tasks`} counts={[{ value: "open", label: "Open", count: 2, tone: "info", href: "/tasks?state=open" }]} />);
  const link = within(screen.getByRole("list", { name: "Tasks" })).getByRole("link");

  expect(link.getAttribute("href")).toBe("/tasks?state=open");
  expect(link.textContent).toContain("2 tasks");
});

// TODO-CASE the long texts of a record are shown one at a time, and what is not there has no tab
test("the long texts of a record are shown one at a time, and what is not there has no tab", async () => {
  const user = userEvent.setup({ delay: null });
  const view = show(<TextParts parts={[textPart("Purpose", "why it is"), false]} />);
  expect(screen.queryByRole("tab")).toBeNull();
  expect(screen.getByText("why it is")).toBeTruthy();
  view.unmount();

  show(<TextParts parts={[textPart("Purpose", "why it is"), textPart("Method", "how it goes")]} />);
  expect(screen.getAllByRole("tab").map((tab) => tab.textContent)).toEqual(["Purpose", "Method"]);
  expect(screen.queryByText("how it goes")).toBeNull();
  await user.click(screen.getByRole("tab", { name: "Method" }));
  expect(screen.getByText("how it goes")).toBeTruthy();
});

// TODO-CASE what happened is listed in the order given, each with who did it, when and why
test("what happened is listed in the order given, each with who did it, when and why", () => {
  show(
    <ChangeList
      changes={[
        { id: 1, title: "Opened", who: "ann", at: "2027-03-01T00:00:00Z", reason: "found in a run" },
        { id: 2, title: "Closed", who: "bob", at: "2027-03-02T00:00:00Z" },
      ]}
    />,
  );
  const [opened, closed] = screen.getAllByRole("listitem");

  expect(opened!.textContent).toContain("Opened");
  expect(opened!.textContent).toContain("ann");
  expect(opened!.textContent).toContain("found in a run");
  expect(opened!.querySelector("time")!.getAttribute("datetime")).toBe("2027-03-01T00:00:00Z");
  expect(closed!.textContent).toContain("Closed");
  expect(closed!.querySelectorAll("p")).toHaveLength(1);
});

// TODO-CASE a state mark and a badge carry the value of their state as data-state, and none without one
test("a state mark and a badge carry the value of their state as data-state, and none without one", () => {
  show(
    <>
      <Status tone="good" state="VERIFIED">
        Verified
      </Status>
      <Status tone="neutral" state={null}>
        Unknown
      </Status>
      <Badge tone="warn" state="OPEN">
        Open
      </Badge>
      <Badge tone="info">Plain</Badge>
    </>,
  );

  expect(screen.getByText("Verified").getAttribute("data-state")).toBe("VERIFIED");
  expect(screen.getByText("Unknown").hasAttribute("data-state")).toBe(false);
  expect(screen.getByText("Open").getAttribute("data-state")).toBe("OPEN");
  expect(screen.getByText("Plain").hasAttribute("data-state")).toBe(false);
});
