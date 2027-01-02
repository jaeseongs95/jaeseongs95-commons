// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2027 Jaeseong Song
// The entry "@jaeseongs95/commons-web/console": the lists, the filters, the table, the search, the frames of the pages and the
// contract of the kits. The kit of each kind of device has an entry of its own, so that a device loads only its own.
export { SelectPill } from "./bar-filters.js";
export { ListPager, useDetails } from "./common.js";
export { SearchBox } from "./controls.js";
export { Entry, EntryCard } from "./entry.js";
export { FilePreview } from "./file-preview.js";
export { type FileFacts, FileGrid, type FileGridProps, FileName, shortFileName, typeName } from "./files.js";
export { anyOption, chosenOf, useFilters, useLimit } from "./filters.js";
export { Finder, type FinderProps, forgetFound, type Hit, type Target } from "./finder.js";
export { Console, noteWithoutMenu } from "./frame.js";
export type { Column, DetailProps, Filter, FiltersProps, Frame, Kit, PageProps, Panel, RecordsProps } from "./kit.js";
export { useKit } from "./kit.js";
export { KitProvider } from "./kit-provider.js";
export { choicesOf, EmptyList, type ListSort, nameFilter, SortMenu } from "./list.js";
export { MasterDetail } from "./master-detail.js";
export { type Narrowed, type Narrowing, useNarrowed } from "./narrow.js";
export { currentItem, type NavGroup, type NavItem } from "./nav.js";
export { NumberedText } from "./numbered-text.js";
export { type LinkedRecords, type LinkGroup, RecordLinks } from "./record-links.js";
export { deviceActions, Flash, MAIN_ID, SkipLink, useThemeActions } from "./shared.js";
