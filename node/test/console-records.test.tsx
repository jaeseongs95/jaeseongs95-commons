// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Linked records and forms in the frames of the console.
import { router } from "@inertiajs/react";
import { act, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { useState } from "react";
import { afterEach, describe, expect, test } from "vitest";
import { FileGrid } from "../src/console/files.js";
import { useKit } from "../src/console/kit.js";
import { RecordLinks } from "../src/console/record-links.js";
import { t } from "../src/core/i18n.js";
import type { Device } from "../src/core/types.js";
import { Form, LeaveButton, usePageForm } from "../src/inertia/form.js";
import { useProps } from "../src/inertia/props.js";
import { Dialog } from "../src/ui/dialog.js";
import { Choice, Field, Input } from "../src/ui/field.js";
import { closePage, dialog } from "./console-app.js";
import { openScreen } from "./console-site.js";

veridgerKind("UI");

afterEach(closePage);

function Links() {
  const { Page } = useKit();
  return (
    <Page title="Item">
      <RecordLinks
        groups={[{ title: "Items", list: "/items?of=ITEM-1", items: [{ entity: "item", id: "ITEM-2" }, { entity: "other", id: "X-1" }] }]}
        hrefOf={(entity, id) => (entity === "item" ? `/items/${id}` : null)}
        status={(_, state) => <span>state {state}</span>}
        lookup={(entity, id) => (entity === "item" ? { title: `Title of ${id}`, state: "OPEN" } : undefined)}
      />
      <FileGrid
        name="files"
        label="Files"
        rows={[{ fileName: "a.txt", mediaType: "text/plain", sizeBytes: 3 }]}
        viewHref={(file) => `/files/view?name=${file.fileName}`}
        downloadHref={(file) => `/files/download?name=${file.fileName}`}
      />
    </Page>
  );
}

// TODO-CASE linked records are listed with what the application knows of them, and a file with the ways to view and download it
test("linked records are listed with what is known of them, and a file with the ways to view and download it", async () => {
  await openScreen("desktop", Links);

  expect(screen.getByRole("link", { name: "Title of ITEM-2" }).getAttribute("href")).toBe("/items/ITEM-2");
  expect(screen.getByText("state OPEN")).toBeTruthy();
  expect(screen.getAllByText("X-1").length, "a record without a page is still listed").toBeGreaterThan(0);
  expect(screen.queryByRole("link", { name: "X-1" })).toBeNull();
  expect(screen.getByRole("link", { name: t("item.openList") }).getAttribute("href")).toBe("/items?of=ITEM-1");
  expect(screen.getByRole("link", { name: `${t("attachment.view")}: a.txt` }).getAttribute("href")).toBe("/files/view?name=a.txt");
  expect(screen.getByRole("link", { name: `${t("history.attachment.download")}: a.txt` }).getAttribute("href")).toBe("/files/download?name=a.txt");
});

function Preset({ onClose }: { onClose: () => void }) {
  const form = usePageForm("/presets", { name: "", confirm: false });
  return (
    <Dialog open onClose={onClose} title="Preset">
      <Form form={form} save="Save preset">
        <Field label="Preset name">{(control) => <Input {...control} {...form.bind("name")} />}</Field>
        <Choice label="Confirmed" {...form.check("confirm")} />
      </Form>
    </Dialog>
  );
}

function Grant() {
  const { Page } = useKit();
  const form = usePageForm("/grants", { note: "" });
  const [open, setOpen] = useState<"grant" | "preset" | null>(null);
  const [edited, setEdited] = useState(true);
  return (
    <Page title="Grants">
      <button type="button" onClick={() => setOpen("grant")}>
        Add
      </button>
      {edited && (
        <Form form={form} save="Save text" extra={<LeaveButton then={() => setEdited(false)} />}>
          <Field label="Text">{(control) => <Input {...control} {...form.bind("note")} />}</Field>
        </Form>
      )}
      <Dialog open={open !== null} onClose={() => setOpen(null)} title="Grant">
        <button type="button" onClick={() => setOpen("preset")}>
          Save as preset
        </button>
        {open === "preset" && <Preset onClose={() => setOpen("grant")} />}
      </Dialog>
    </Page>
  );
}

type User = Awaited<ReturnType<typeof openScreen>>["user"];
const question = () => screen.findByRole("alertdialog", { name: t("modal.dirtyMessage") });
const answerQuestion = async (user: User, answer: "modal.dirtyKeep" | "modal.dirtyDiscard") =>
  user.click(within(await question()).getByRole("button", { name: t(answer) }));

// TODO-CASE a way back that leaves only one form asks first when something typed would be lost
test("a way back that leaves only one form asks first when something typed would be lost", async () => {
  const { user } = await openScreen("desktop", Grant);
  const text = screen.getByRole<HTMLInputElement>("textbox", { name: "Text" });
  const cancel = () => screen.getByRole("button", { name: t("common.cancel") });
  await user.type(text, "more");

  await user.click(cancel());
  await answerQuestion(user, "modal.dirtyKeep");
  expect(text.value).toBe("more");
  await user.click(cancel());
  await answerQuestion(user, "modal.dirtyDiscard");

  await waitFor(() => expect(screen.queryByRole("textbox", { name: "Text" })).toBeNull());
});

describe.each<Device>(["desktop", "tablet", "phone"])("on a %s", (device) => {
  // TODO-CASE a dialog over a dialog goes without a question while nothing is typed, and a ticked box counts as typed input
  test("a dialog over a dialog goes without a question while nothing is typed, and a ticked box counts as typed input", async () => {
    const { user } = await openScreen(device, Grant);
    await user.click(screen.getByRole("button", { name: "Add" }));
    const open = async () => {
      await user.click(within(await dialog("Grant")).getByRole("button", { name: "Save as preset" }));
      return within(await dialog("Preset"));
    };

    await user.click((await open()).getByRole("button", { name: t("common.cancel") }));
    expect(screen.queryByRole("alertdialog")).toBeNull();
    await waitFor(() => expect(screen.queryByRole("dialog", { name: "Preset" })).toBeNull());

    const preset = await open();
    const box = preset.getByRole<HTMLInputElement>("checkbox", { name: "Confirmed" });
    await user.click(box);
    await user.click(preset.getByRole("button", { name: t("common.cancel") }));
    await answerQuestion(user, "modal.dirtyKeep");
    expect(box.checked).toBe(true);
    await user.keyboard("{Escape}");
    await answerQuestion(user, "modal.dirtyDiscard");
    await waitFor(() => expect(screen.queryByRole("dialog", { name: "Preset" })).toBeNull());
    expect(await dialog("Grant")).toBeTruthy();
  });
});

function Change({ onClose }: { onClose: () => void }) {
  const form = usePageForm("/items/status", { note: "" });
  return (
    <Dialog open onClose={onClose} title="Change">
      {form.refusal && <p>{form.refusal}</p>}
      <Form form={form} save="Send">
        <Field label="Note">{(control) => <Input {...control} {...form.bind("note")} />}</Field>
      </Form>
    </Dialog>
  );
}

function Item() {
  const { Page } = useKit();
  const { name = "First record" } = useProps<{ name?: string }>();
  const [open, setOpen] = useState(false);
  return (
    <Page title={name}>
      <button type="button" onClick={() => setOpen(true)}>
        Change it
      </button>
      {open && <Change onClose={() => setOpen(false)} />}
    </Page>
  );
}

// TODO-CASE the page of another record starts anew, while a refused write on the same record keeps its dialog
test("the page of another record starts anew, while a refused write on the same record keeps its dialog", async () => {
  const { user, answer } = await openScreen("desktop", Item);
  answer(() => ({ status: 400, page: { component: "screen", url: "/items", props: { formErrorDetail: "Refused." } } }));
  await user.click(screen.getByRole("button", { name: "Change it" }));
  const change = within(await dialog("Change"));
  await user.type(change.getByRole("textbox", { name: "Note" }), "why");
  await user.click(change.getByRole("button", { name: "Send" }));
  await change.findAllByText("Refused.");
  expect(change.getByRole<HTMLInputElement>("textbox", { name: "Note" }).value).toBe("why");

  answer(() => ({ page: { component: "screen", url: "/items/2", props: { name: "Another record" } } }));
  act(() => router.visit("/items/2"));

  await screen.findByRole("heading", { name: "Another record" });
  await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
});
