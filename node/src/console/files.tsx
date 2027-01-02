// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// Files as a list of records, and the words for their types and names.
import { Download, Eye } from "lucide-react";
import type { ReactNode } from "react";
import { bytes } from "../core/format.js";
import { t } from "../core/i18n.js";
import { ButtonLink } from "../ui/button.js";
import { MiddleTruncate, shortName } from "../ui/middle-truncate.js";
import { None, Time } from "../ui/text.js";
import { type Column, useKit } from "./kit.js";

/** A file as the server describes it. */
export interface FileFacts {
  fileName: string;
  mediaType: string;
  sizeBytes: number;
}

/** A media type in words a reader knows; one without such a word stays as it is. */
export function typeName(mediaType: string): string {
  const base = mediaType.split(";", 1)[0]!.trim().toLowerCase();
  if (base === "text/markdown") return "Markdown";
  if (base === "text/plain") return t("attachment.type.text");
  if (base.startsWith("image/")) return t("attachment.type.image", base.slice("image/".length).toUpperCase());
  if (base === "application/json") return "JSON";
  if (base === "application/pdf") return "PDF";
  if (base === "application/zip") return "ZIP";
  return base;
}

/** The longest file name that is shown whole, and how much of the end of a longer one always stays. */
const CUT = { keepEnd: 16, longAfter: 40 };

/** A long name keeps its beginning and its end: the end is what tells the files of one series apart. */
export const FileName = ({ name }: { name: string }) => <MiddleTruncate text={name} {...CUT} />;

/** The same shortening for a place that takes a text only; the place gives a way to the whole name. */
export const shortFileName = (name: string): string => shortName(name, CUT);

export interface FileGridProps<T> {
  /** The key under which the order and the widths of the columns are remembered. */
  name: string;
  label: string;
  rows: T[];
  viewHref: (file: T) => string;
  downloadHref: (file: T) => string;
  /** Whether the file can be viewed and downloaded. */
  takes?: (file: T) => boolean;
  state?: (file: T) => ReactNode;
  /** When the file was recorded, where the server tells it. */
  at?: (file: T) => string | null | undefined;
  /** Opens a popup about the file; without it the name leads to the page that shows the file. */
  onOpen?: (file: T) => void;
  /** Says why there is no row, where the list is narrowed. */
  empty?: ReactNode;
}

/** Files as a grid: what each is, and buttons that view and download it. */
export function FileGrid<T extends FileFacts>({ name, label, rows, viewHref, downloadHref, takes = () => true, state, at, onOpen, empty }: FileGridProps<T>) {
  const { Records } = useKit();
  const columns: (Column<T> | false)[] = [
    { key: "name", header: t("attachment.col.name"), main: true, cell: (file) => <FileName name={file.fileName} /> },
    { key: "type", header: t("attachment.col.type"), desktopOnly: true, cell: (file) => typeName(file.mediaType) },
    { key: "size", header: t("attachment.col.size"), align: "end", cell: (file) => bytes(file.sizeBytes) },
    !!at && { key: "at", header: t("attachment.col.date"), cell: (file) => <Time at={at(file)} className="text-muted" /> },
    !!state && { key: "state", header: t("common.status"), cell: state },
    {
      key: "files",
      header: t("attachment.col.actions"),
      essential: true,
      cell: (file) =>
        takes(file) ? (
          <span className="-my-1 inline-flex">
            <ButtonLink look="ghost" href={viewHref(file)} label={`${t("attachment.view")}: ${file.fileName}`} icon={<Eye />} />
            <ButtonLink plain download look="ghost" href={downloadHref(file)} label={`${t("history.attachment.download")}: ${file.fileName}`} icon={<Download />} />
          </span>
        ) : (
          <None />
        ),
    },
  ];
  return (
    <Records
      name={name}
      label={label}
      rows={rows}
      rowKey={viewHref}
      href={onOpen ? undefined : (file) => (takes(file) ? viewHref(file) : null)}
      onOpen={onOpen}
      columns={columns.filter((column) => !!column)}
      // a phone has no columns and no menu either: a press on the row opens the popup or the page of the file, which has both
      item={(file) => ({
        title: <FileName name={file.fileName} />,
        status: state?.(file),
        facts: [typeName(file.mediaType), bytes(file.sizeBytes), at?.(file) ? <Time key="at" at={at(file)} /> : null],
      })}
      empty={empty ?? <None />}
    />
  );
}
