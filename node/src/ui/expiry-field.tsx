// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The time at which something ends, chosen with the picker of the browser or by a number of days.
import { Button } from "./button.js";
import { Field, Input } from "./field.js";

/** The instant that many days from now, as a server reads it: without parts of a second. */
export const daysFromNow = (days: number): string => new Date(Date.now() + days * 86_400_000).toISOString().replace(/\.\d{3}Z$/, "Z");

/** The time of the server as the picker of the browser writes it, in the time zone of the browser. */
function toPicker(iso: string): string {
  const at = new Date(iso);
  if (!iso || Number.isNaN(at.getTime())) return "";
  return new Date(at.getTime() - at.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

const fromPicker = (local: string) => (local ? new Date(local).toISOString().replace(/\.\d{3}Z$/, "Z") : "");

/** `value` is an instant, or empty for one that never ends. A half-typed time is "invalid", which a server refuses. */
export function ExpiryField({
  value,
  onChange,
  error,
  label,
  name,
  quick,
}: {
  value: string;
  onChange: (value: string) => void;
  error?: string;
  label: string;
  /** The name of the input in the form. */
  name: string;
  /** Buttons for the usual choices; no days stands for never. */
  quick: { label: string; days: number }[];
}) {
  return (
    <div className="grid content-start gap-2">
      <Field label={label} error={error}>
        {(control) => (
          <Input
            {...control}
            type="datetime-local"
            name={name}
            value={toPicker(value)}
            // a half-typed time reads as empty, which would mean "never": it is sent as it is not, so the server refuses it
            onChange={(event) => onChange(event.target.validity.badInput ? "invalid" : fromPicker(event.target.value))}
          />
        )}
      </Field>
      <div className="flex flex-wrap gap-2">
        {quick.map((one) => (
          <Button key={one.label} onClick={() => onChange(one.days ? daysFromNow(one.days) : "")}>
            {one.label}
          </Button>
        ))}
      </div>
    </div>
  );
}
