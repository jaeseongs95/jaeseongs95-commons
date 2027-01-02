// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// A removal that asks for the exact name first.
import type { ReactNode } from "react";
import { Field, Input } from "../ui/field.js";
import { Code } from "../ui/text.js";
import { Form, usePageForm } from "./form.js";

export function TypedConfirm({
  action,
  hidden,
  field,
  label,
  nameHint,
  expected,
  save,
  onClose,
  children,
}: {
  action: string;
  hidden: Record<string, string>;
  /** The name of the field in the form, which the server reads. */
  field: string;
  label: string;
  /** What stands before the name to type, such as "Type". */
  nameHint: string;
  expected: string;
  save: string;
  onClose: () => void;
  /** What the removal takes away, above the field. */
  children?: ReactNode;
}) {
  const form = usePageForm(action, { [field]: "" }, { hidden, onSaved: onClose });
  const typed = String(form.data[field] ?? "").trim();
  return (
    <Form
      form={{ ...form, refusal: form.error(field) ?? form.refusal }}
      save={save}
      look="danger"
      blocked={typed === "" || typed !== expected.trim()}
    >
      {children}
      <Field
        label={label}
        error={form.error(field)}
        hint={
          <>
            {nameHint} <Code>{expected}</Code>
          </>
        }
      >
        {(control) => <Input {...control} {...form.bind(field)} required />}
      </Field>
    </Form>
  );
}
