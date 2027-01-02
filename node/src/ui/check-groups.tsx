// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Many boxes in named groups, each group with a box for all of it, and a longer help for a box behind a button.
import { CircleHelp } from "lucide-react";
import { type ReactNode, useState } from "react";
import { Button } from "./button.js";
import { Choice } from "./field.js";

export interface CheckItem {
  value: string;
  label: ReactNode;
  /** A short line that is needed to choose; the help takes its place while it is open. */
  hint?: ReactNode;
  /** The longer help, and the name of the button that shows it. */
  help?: { text: ReactNode; label: string };
}

export interface CheckGroup {
  key: string;
  /** What the group is, told to a screen reader. */
  name: string;
  /** The box for all of the group; none for a box that stands alone. */
  title?: ReactNode;
  members: CheckItem[];
}

export function CheckGroups({
  groups,
  checked,
  onToggle,
  name,
  sentValue = (value) => value,
}: {
  groups: CheckGroup[];
  checked: readonly string[];
  onToggle: (values: string[], on: boolean) => void;
  /** The name of the boxes in the form. */
  name: string;
  /** What a box sends, where it is more than its value. */
  sentValue?: (value: string) => string;
}) {
  const [helped, setHelped] = useState<string | null>(null);
  return (
    // side by side where there is room: one under another, the boxes were several screens long
    <div className="@container">
      <div className="grid border-t @xl:grid-cols-2 @xl:gap-x-4">
        {groups.map((group) => {
          const values = group.members.map((member) => member.value);
          const all = values.every((value) => checked.includes(value));
          const some = values.some((value) => checked.includes(value));
          return (
            <fieldset key={group.key} className="min-w-0 border-b px-3 py-2">
              <legend className="sr-only">{group.name}</legend>
              {group.title && (
                <Choice
                  label={<span className="font-semibold">{group.title}</span>}
                  checked={all}
                  ref={(box) => {
                    if (box) box.indeterminate = some && !all;
                  }}
                  onChange={(event) => onToggle(values, event.target.checked)}
                />
              )}
              {/* the boxes of a group stand beside each other where they fit: one a line, they were screens long */}
              <div className={group.title ? "grid grid-cols-[repeat(auto-fill,minmax(10rem,1fr))] items-start gap-x-2 pl-6" : undefined}>
                {group.members.map((member) => {
                  const open = helped === member.value;
                  return (
                    <div key={member.value}>
                      <div className="flex items-start gap-2">
                        <Choice
                          className="min-w-0 flex-1"
                          name={name}
                          value={sentValue(member.value)}
                          checked={checked.includes(member.value)}
                          onChange={(event) => onToggle([member.value], event.target.checked)}
                          label={member.label}
                          hint={open ? undefined : member.hint}
                        />
                        {member.help && <Button look="ghost" label={member.help.label} icon={<CircleHelp />} aria-expanded={open} onClick={() => setHelped(open ? null : member.value)} />}
                      </div>
                      {open && member.help && <p className="pb-2 pl-6 text-sm text-muted">{member.help.text}</p>}
                    </div>
                  );
                })}
              </div>
            </fieldset>
          );
        })}
      </div>
    </div>
  );
}
