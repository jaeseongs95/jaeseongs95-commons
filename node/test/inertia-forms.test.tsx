// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The forms and questions of the pages: what is typed is not lost without a question, and it is sent once and only when finished.
import { act, fireEvent, screen, waitFor, within } from "@testing-library/react";
import { veridgerKind } from "@jaeseongs95/veridger-test-adapter/veridger-sdk.js";
import { afterEach, expect, test } from "vitest";
import { t } from "../src/core/i18n.js";
import {
  closePage,
  dialog,
  endComposition,
  enterAfterComposition,
  held,
  menuLink,
  type Opened,
  openPage,
  sample,
  told,
  withProps,
} from "./console-app.js";

veridgerKind("UI");

afterEach(closePage);

const button = (scope: HTMLElement, name: string) => within(scope).getByRole<HTMLButtonElement>("button", { name });
const question = () => screen.findByRole("alertdialog", { name: t("modal.dirtyMessage") });
const keep = async (user: Opened["user"]) => user.click(button(await question(), t("modal.dirtyKeep")));
const discard = async (user: Opened["user"]) => user.click(button(await question(), t("modal.dirtyDiscard")));
const gone = () => waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
/** The part of a dialog that scrolls. */
const scrolled = (element: Element) => element.closest(".overflow-y-auto");

async function policy(user: Opened["user"]) {
  await user.click(screen.getByRole("button", { name: "Change" }));
  const form = await dialog("Policy");
  const value = within(form).getByRole<HTMLInputElement>("spinbutton", { name: "Value" });
  return { form, value };
}

// TODO-CASE the button that saves a form of a dialog stands outside of what scrolls and still sends that form, also by Enter
test("the button that saves a form of a dialog stands outside of what scrolls and still sends that form, also by Enter", async () => {
  const { user, sent } = await openPage("files");
  const { form, value } = await policy(user);
  const save = button(form, "Save policy");

  expect(scrolled(value)).not.toBeNull();
  expect(scrolled(save)).toBeNull();
  expect(scrolled(button(form, t("common.cancel")))).toBeNull();
  expect(save.form).toBe(value.form);
  // the content comes before its actions in the order of the focus
  expect(value.compareDocumentPosition(save) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();

  await user.type(value, "{Enter}");
  await waitFor(() => expect(sent).toHaveLength(1));
  expect(sent[0]!.url).toBe("/files/policy");
});

// TODO-CASE Enter that only ends a composed letter sends no form, and the Enter after it does
test("Enter that only ends a composed letter sends no form, and the Enter after it does", async () => {
  const { user, sent } = await openPage("files");
  const { value } = await policy(user);
  /** The default of the browser for Enter in a field: it sends the form unless the key was held back. */
  const sends = (passed: boolean) => {
    if (passed) act(() => value.form!.requestSubmit());
    return passed;
  };

  expect(sends(fireEvent.keyDown(value, { key: "Enter", isComposing: true }))).toBe(false);
  // Safari sends it just after the composition has ended, without isComposing
  endComposition(value);
  expect(sends(enterAfterComposition(value, 5))).toBe(false);
  expect(sent).toHaveLength(0);

  sends(enterAfterComposition(value, 60));
  await waitFor(() => expect(sent).toHaveLength(1));
});

// TODO-CASE Cancel over typed input asks before it closes, and keeping goes back to what was typed
test("Cancel over typed input asks before it closes, and keeping goes back to what was typed", async () => {
  const { user, sent } = await openPage("files");
  const { form, value } = await policy(user);
  await user.clear(value);
  await user.type(value, "7");

  await user.click(button(form, t("common.cancel")));
  await keep(user);
  expect(value.value).toBe("7");
  await user.click(button(form, t("common.cancel")));
  await discard(user);
  await gone();
  expect(sent).toEqual([]);
});

// TODO-CASE while a form is being sent its Cancel is disabled and its dialog stays
test("while a form is being sent its Cancel is disabled and its dialog stays", async () => {
  const { user, answer } = await openPage("files");
  const write = held();
  answer(() => write.reply);
  const { form } = await policy(user);
  await user.click(button(form, "Save policy"));

  await waitFor(() => expect(button(form, t("common.cancel")).disabled).toBe(true));
  await user.keyboard("{Escape}");
  expect(screen.queryByRole("dialog")).not.toBeNull();
  await act(async () => write.release({ page: sample("files") }));
  await gone();
});

// TODO-CASE the way back works as soon as its button can be pressed again after a refusal
test("the way back works as soon as its button can be pressed again after a refusal", async () => {
  const page = sample("files");
  const { user, answer } = await openPage(page);
  const write = held();
  answer(() => write.reply);
  const { form, value } = await policy(user);
  await user.clear(value);
  await user.type(value, "7");
  await user.click(button(form, "Save policy"));
  await waitFor(() => expect(button(form, t("common.cancel")).disabled).toBe(true));

  // pressed in the moment in which it is drawn as one that can be pressed, before anything else has run
  const back = button(form, t("common.cancel"));
  let pressed = false;
  const watch = new MutationObserver(() => {
    if (back.disabled) return;
    watch.disconnect();
    pressed = true;
    back.click();
  });
  watch.observe(back, { attributes: true });
  write.release({ status: 400, page: withProps(page, { formErrorDetail: "Refused." }) });

  await waitFor(() => expect(pressed).toBe(true));
  expect(await question()).toBeTruthy();
});

// TODO-CASE a refused form says that its attempt used up the confirmation of the sign-in only when it did (%s)
test.each([true, false])("a refused form says that its attempt used up the confirmation of the sign-in only when it did (%s)", async (spent) => {
  const page = sample("files");
  const { user, answer } = await openPage(page, { app: { reauthSpent: spent } });
  answer(() => ({ status: 409, page: withProps(page, { formErrorDetail: "The content changed.", formOutdated: true }) }));

  await user.click(screen.getByRole("button", { name: "Save" }));

  await screen.findByText("The content changed.");
  expect(screen.queryByText(t("reauth.spent")) !== null).toBe(spent);
});

// TODO-CASE a question that asks for the sign-in again does not close over a typed token without asking
test("a question that asks for the sign-in again does not close over a typed token without asking", async () => {
  const { user } = await openPage("sensitive");
  await user.click(screen.getByRole("button", { name: "Ask" }));
  const asked = await screen.findByRole("alertdialog", { name: "Revoke key" });
  const token = asked.querySelector<HTMLInputElement>('input[name="token"]')!;
  expect(within(asked).getAllByRole("button", { name: t("common.cancel") })).toHaveLength(1);
  expect(within(asked).queryByRole("button", { name: "Revoke" })).toBeNull();
  await user.type(token, "secret");

  for (const leave of [() => user.keyboard("{Escape}"), () => user.click(button(asked, t("common.cancel")))]) {
    await leave();
    await keep(user);
    expect(token.value).toBe("secret");
  }
  await user.keyboard("{Escape}");
  await discard(user);
  await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
});

// TODO-CASE a sensitive action is offered and sent once the sign-in is confirmed, and its content shown then
test("a sensitive action is offered and sent once the sign-in is confirmed, and its content shown then", async () => {
  const { user, sent } = await openPage("sensitive", { props: { stepUpVerified: true } });
  expect(screen.getByText("behind the confirmation")).toBeTruthy();
  await user.click(screen.getByRole("button", { name: "Ask" }));
  const asked = await screen.findByRole("alertdialog", { name: "Revoke key" });

  await user.click(button(asked, "Revoke"));

  await waitFor(() => expect(sent.map((one) => [one.method, one.url])).toEqual([["POST", "/revoke"]]));
  await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
});

// TODO-CASE the sign-in through a provider leads to its path with the address to come back to
test("the sign-in through a provider leads to its path with the address to come back to", async () => {
  await openPage("sensitive", { props: { stepUpMethod: "oidc" } });
  expect(screen.queryByText("behind the confirmation")).toBeNull();
  const link = screen.getByRole("link", { name: t("reauth.oidc.button") });
  expect(new URL(link.getAttribute("href")!, location.origin).pathname).toBe("/reauth/oidc");
  expect(new URL(link.getAttribute("href")!, location.origin).searchParams.get("returnTo")).toBe("/sensitive");
});

// TODO-CASE a removal is offered only once its exact name is typed, and closes only when the server took it
test("a removal is offered only once its exact name is typed, and closes only when the server took it", async () => {
  const page = sample("remove");
  const { user, sent, answer, answered } = await openPage(page);
  const name = screen.getByRole("textbox", { name: "Name" });
  const remove = screen.getByRole<HTMLButtonElement>("button", { name: "Remove" });
  expect(remove.disabled).toBe(true);
  await user.type(name, "sampl");
  expect(remove.disabled).toBe(true);
  await user.type(name, "e");
  expect(remove.disabled).toBe(false);

  answer(() => ({ page: withProps(page, { formErrorDetail: "Refused.", fieldErrors: { confirm: "Still in use." } }) }));
  await user.click(remove);
  await answered();
  expect((await screen.findByRole("alert")).textContent).toContain("Still in use.");
  expect(name.getAttribute("aria-invalid")).toBe("true");
  expect(told.removed).toBe(0);

  answer(() => ({ page }));
  await user.click(remove);
  await waitFor(() => expect(told.removed).toBe(1));
  expect(sent.at(-1)!.form).toEqual({ id: "7", confirm: "sample" });
});

// TODO-CASE after each save the focus goes to the text of the save, or to the input that was refused
test("after each save the focus goes to the text of the save, or to the input that was refused", async () => {
  const page = sample("settings");
  const { user, answer } = await openPage(page);
  const saved = () => document.activeElement?.textContent?.includes("Saved.");
  const save = () => user.click(screen.getByRole("button", { name: "Save" }));

  answer(() => ({ page: withProps(page, { saved: true }) }));
  await save();
  await waitFor(() => expect(saved()).toBe(true));

  // the same answer once more moves the focus anew
  await save();
  await waitFor(() => expect(saved()).toBe(true));

  answer(() => ({ page: withProps(page, { saved: false, formErrorDetail: "Refused.", fieldErrors: { name: "Taken." } }) }));
  await save();
  await waitFor(() => expect(document.activeElement).toBe(screen.getByRole("textbox", { name: "Name" })));
  expect(screen.queryByText("Saved.")).toBeNull();
});

// TODO-CASE a link used while a write is being sent says that it waits for the write, and the address stays
test("a link used while a write is being sent says that it waits for the write, and the address stays", async () => {
  const { user, sent, answer } = await openPage("files");
  const write = held();
  answer(() => write.reply);
  const shown = location.pathname;

  await user.click(screen.getByRole("button", { name: "Save" }));
  await waitFor(() => expect(sent).toHaveLength(1));
  await user.click(menuLink("Tasks"));

  expect(sent).toHaveLength(1);
  expect(location.pathname).toBe(shown);
  expect(await screen.findByText(t("navigation.writePending"))).toBeTruthy();
});
